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
                    "plugins.dnd.hint",
                    "plugins.result.unsupported-package-format",
                    "plugins.result.dependency-missing",
                    "plugins.result.dependency-incompatible",
                    "plugins.result.batch-partial-failed",
                    "market.incompatible.dependency-cycle",
                    "market.dependencies.resolving",
                    "market.dependencies.blocked",
                    "market.dependencies.confirm.title",
                    "market.dependencies.confirm.message",
                    "market.dependencies.confirm.permissions",
                    "market.dependencies.progress",
                    "market.dependencies.completed",
                    "market.dependencies.aborted",
                    "market.dependencies.cancelled")) {
                assertTrue(loc.contains(key), bundle + " missing key " + key);
                assertFalse(loc.text(key).isBlank(), bundle + " blank key " + key);
            }
        }
    }

    @Test
    void dragAndDropRegistersTransferHandlerAcceptsJarAndZipRejectsUnsupportedAndTogglesHighlight() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");
        final PluginLocalization i18n = loadLocalization("META-INF/turboism/i18n/messages.properties", Locale.ENGLISH);
        final java.util.concurrent.atomic.AtomicInteger chooserInstallCalls =
                new java.util.concurrent.atomic.AtomicInteger();
        final java.util.concurrent.atomic.AtomicReference<List<java.nio.file.Path>> droppedPaths =
                new java.util.concurrent.atomic.AtomicReference<>();
        final CountDownLatch droppedDone = new CountDownLatch(1);
        final CorePluginManagement management = new CorePluginManagement() {
            @Override
            public List<PluginInfo> plugins() {
                return SAMPLE_PLUGINS;
            }

            @Override
            public OperationResult install() {
                chooserInstallCalls.incrementAndGet();
                return OperationResult.rejected("SHOULD_NOT_OPEN_CHOOSER", "Chooser should not be invoked");
            }

            @Override
            public void requestInstallPaths(
                    final List<java.nio.file.Path> packagePaths, final Consumer<OperationResult> onCompleted) {
                droppedPaths.set(List.copyOf(packagePaths));
                onCompleted.accept(OperationResult.accepted("PLUGIN_HOT_APPLIED", "Applied"));
                droppedDone.countDown();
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
                    final javax.swing.JScrollPane scrollPane = (javax.swing.JScrollPane)
                            SwingUtilities.getAncestorOfClass(javax.swing.JScrollPane.class, table);
                    final javax.swing.JPanel emptyState = (javax.swing.JPanel) get(windows, "pluginTableEmptyState");
                    final ActionFeedback feedback = (ActionFeedback) get(windows, "pluginFeedback");

                    assertNotNull(table.getTransferHandler(), "pluginTable must have TransferHandler");
                    assertNotNull(scrollPane.getTransferHandler(), "pluginTableScroll must have TransferHandler");
                    assertNotNull(emptyState.getTransferHandler(), "pluginTableEmptyState must have TransferHandler");

                    // Toggle highlight state cleanly
                    assertFalse(windows.isDropHighlightActive());
                    windows.setDropHighlight(true);
                    assertTrue(windows.isDropHighlightActive());
                    windows.setDropHighlight(false);
                    assertFalse(windows.isDropHighlightActive());

                    // Drop unsupported .txt file -> rejected with localized feedback, no install invoked
                    final java.awt.datatransfer.Transferable badTransferable =
                            fileListTransferable(List.of(new java.io.File("/tmp/readme.txt")));
                    final javax.swing.TransferHandler.TransferSupport badSupport =
                            new javax.swing.TransferHandler.TransferSupport(table, badTransferable);
                    assertTrue(table.getTransferHandler().canImport(badSupport));
                    assertFalse(table.getTransferHandler().importData(badSupport));
                    assertTrue(feedback.isErrorTone());
                    assertEquals(i18n.text("plugins.result.unsupported-package-format"), feedback.statusText());
                    assertEquals(0, chooserInstallCalls.get());

                    // Drop valid .jar and .zip files -> calls requestInstallPaths directly without chooser
                    final java.io.File jarFile = new java.io.File("/tmp/plugin-a.jar");
                    final java.io.File zipFile = new java.io.File("/tmp/plugin-b.zip");
                    final java.awt.datatransfer.Transferable goodTransferable =
                            fileListTransferable(List.of(jarFile, zipFile));
                    final javax.swing.TransferHandler.TransferSupport goodSupport =
                            new javax.swing.TransferHandler.TransferSupport(emptyState, goodTransferable);
                    assertTrue(emptyState.getTransferHandler().canImport(goodSupport));
                    assertTrue(emptyState.getTransferHandler().importData(goodSupport));
                } finally {
                    dialog.dispose();
                }
            });
            assertTrue(droppedDone.await(5, TimeUnit.SECONDS), "Dropped install must complete");
            assertEquals(0, chooserInstallCalls.get(), "Drag-and-drop must bypass JFileChooser");
            assertEquals(
                    List.of(java.nio.file.Path.of("/tmp/plugin-a.jar"), java.nio.file.Path.of("/tmp/plugin-b.zip")),
                    droppedPaths.get());
        }
    }

    @Test
    void headerShowsStartupSummaryAndDetailsDialogShowsStartupMetricsAndEdtBreakdown() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");
        final PluginLocalization i18n = loadLocalization("META-INF/turboism/i18n/messages.properties", Locale.ENGLISH);
        final CorePluginManagement.StartupMetrics slowMetrics = new CorePluginManagement.StartupMetrics(
                142L, 3L, 18L, "queue=0 classloader=4 construct=20 context=5 init=85 enable=25 commit=3");
        final CorePluginManagement.StartupMetrics zeroEdtMetrics = new CorePluginManagement.StartupMetrics(
                0L, 0L, 0L, "queue=0 classloader=0 construct=0 context=0 init=0 enable=0 commit=0");
        final List<CorePluginManagement.PluginInfo> pluginsWithMetrics = List.of(
                SAMPLE_PLUGINS.get(0),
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
                        List.of("mesh"),
                        List.of(),
                        Optional.of(slowMetrics)),
                new CorePluginManagement.PluginInfo(
                        "dev.turboism.fast",
                        "Fast Plugin",
                        "1.0.0",
                        "Instant load",
                        "ENABLED",
                        "ENABLED",
                        false,
                        Optional.empty(),
                        "workflow",
                        List.of(),
                        List.of(),
                        Optional.of(zeroEdtMetrics)),
                SAMPLE_PLUGINS.get(2));
        final CorePluginManagement management = new CorePluginManagement() {
            @Override
            public List<PluginInfo> plugins() {
                return pluginsWithMetrics;
            }

            @Override
            public Optional<StartupSummary> startupSummary() {
                return Optional.of(new StartupSummary(320L, 540L, 45L));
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

        try (ShellWindowHost host = new ShellWindowHost()) {
            final PluginManagementWindows windows = new PluginManagementWindows(
                    host, i18n, List::of, management, (owner, panel, row, control) -> () -> true);
            SwingUtilities.invokeAndWait(() -> {
                final JDialog dialog = windows.createPluginsDialog();
                try {
                    final PluginManagementWindows.PluginTableModel model =
                            (PluginManagementWindows.PluginTableModel) get(windows, "pluginTableModel");
                    final JLabel countLabel = (JLabel) get(windows, "pluginCountLabel");
                    model.setPlugins(pluginsWithMetrics);
                    assertEquals("Installed plugins: 3 · Startup: 320 ms (EDT wait: 45 ms)", countLabel.getText());
                } finally {
                    dialog.dispose();
                }

                // Details dialog for plugin with startup metrics and EDT calls
                final JDialog slowDetails = windows.createPluginDetailsDialog(
                        CorePluginManagement.PluginDetails.summary(pluginsWithMetrics.get(1)));
                try {
                    final String text = collectAllText(slowDetails);
                    assertTrue(text.contains("Startup time"), "details must show startup time label");
                    assertTrue(text.contains("142 ms"), "details must show startup duration");
                    assertTrue(text.contains("EDT wait"), "details must show EDT wait label");
                    assertTrue(text.contains("18 ms (3 calls)"), "details must show EDT wait and call count");
                    assertTrue(text.contains("Startup phases"), "details must show phase timeline label");
                    assertTrue(
                            text.contains("queue=0 classloader=4 construct=20 context=5 init=85 enable=25 commit=3"),
                            "details must show phase timeline");
                } finally {
                    slowDetails.dispose();
                }

                // Details dialog for ultra-fast plugin with 0 ms and 0 EDT calls
                final JDialog zeroDetails = windows.createPluginDetailsDialog(
                        CorePluginManagement.PluginDetails.summary(pluginsWithMetrics.get(2)));
                try {
                    final String text = collectAllText(zeroDetails);
                    assertTrue(text.contains("0 ms"), "details must show 0 ms");
                    assertTrue(text.contains("0 ms (no EDT calls)"), "details must cleanly format zero EDT calls");
                } finally {
                    zeroDetails.dispose();
                }

                // Details dialog for disabled plugin without startup metrics
                final JDialog disabledDetails = windows.createPluginDetailsDialog(
                        CorePluginManagement.PluginDetails.summary(pluginsWithMetrics.get(3)));
                try {
                    final String text = collectAllText(disabledDetails);
                    assertTrue(text.contains("Startup time"), "details must render startup time row");
                    assertTrue(text.contains("None"), "missing startup metrics must render None");
                } finally {
                    disabledDetails.dispose();
                }
            });
        }
    }

    @Test
    void allSixI18nBundlesDefineStartupMetricKeys() throws Exception {
        final List<String> requiredKeys = List.of(
                "plugins.column.startup-time",
                "plugins.startup-time.ms",
                "plugins.startup-summary",
                "plugins.startup-summary.with-edt",
                "plugins.details.startup-time",
                "plugins.details.edt-wait",
                "plugins.details.edt-wait.value",
                "plugins.details.edt-wait.none",
                "plugins.details.startup-phases",
                "plugins.column.enabled",
                "plugins.status-filter.all",
                "plugins.status-filter.enabled",
                "plugins.status-filter.disabled",
                "plugins.status-filter.failed",
                "plugins.status-filter.pending",
                "plugins.status-filter.tooltip",
                "plugins.enable.batch.busy",
                "plugins.disable.batch.busy",
                "plugins.uninstall.batch.busy",
                "plugins.uninstall.batch.confirm",
                "plugins.result.batch-empty",
                "plugins.result.batch-enable-applied",
                "plugins.result.batch-enable-pending",
                "plugins.result.batch-enable-partial",
                "plugins.result.batch-disable-applied",
                "plugins.result.batch-disable-pending",
                "plugins.result.batch-disable-partial",
                "plugins.result.batch-uninstall-applied",
                "plugins.result.batch-uninstall-pending",
                "plugins.result.batch-uninstall-partial",
                "plugins.result.batch-uninstall-failed");
        for (final String bundle : ALL_BUNDLES) {
            final Properties props = new Properties();
            try (InputStream stream = getClass().getClassLoader().getResourceAsStream(bundle)) {
                assertNotNull(stream, "missing bundle " + bundle);
                try (InputStreamReader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                    props.load(reader);
                }
            }
            for (final String key : requiredKeys) {
                final String value = props.getProperty(key);
                assertNotNull(value, bundle + " missing key " + key);
                assertFalse(value.isBlank(), bundle + " blank value for key " + key);
            }
        }
    }

    @Test
    void statusFilterCombinesWithRuntimeAndTextAndResetsFromEmptyState() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");
        final PluginLocalization i18n = loadLocalization("META-INF/turboism/i18n/messages.properties", Locale.ENGLISH);
        final List<CorePluginManagement.PluginInfo> catalog = List.of(
                SAMPLE_PLUGINS.get(0),
                SAMPLE_PLUGINS.get(1),
                SAMPLE_PLUGINS.get(2),
                new CorePluginManagement.PluginInfo(
                        "dev.turboism.broken",
                        "Broken Helper",
                        "1.0.0",
                        "Failed plugin",
                        "LOAD_FAILED",
                        "ENABLED",
                        false,
                        Optional.empty(),
                        "modeling",
                        List.of()));
        try (ShellWindowHost host = new ShellWindowHost()) {
            final PluginManagementWindows windows = new PluginManagementWindows(
                    host, i18n, List::of, stubManagement(catalog), (owner, panel, row, control) -> () -> true);
            SwingUtilities.invokeAndWait(() -> {
                final JDialog dialog = windows.createPluginsDialog();
                try {
                    final PluginManagementWindows.PluginTableModel model =
                            (PluginManagementWindows.PluginTableModel) get(windows, "pluginTableModel");
                    final JTable table = (JTable) get(windows, "pluginTable");
                    final JLabel countLabel = (JLabel) get(windows, "pluginCountLabel");
                    final JComboBox<?> statusFilter = (JComboBox<?>) get(windows, "pluginStatusFilter");
                    final JComboBox<?> runtimeFilter = (JComboBox<?>) get(windows, "pluginRuntimeFilter");
                    final TableEmptyState emptyState = (TableEmptyState) get(windows, "pluginTableEmptyState");

                    model.setPlugins(catalog);
                    assertEquals(5, statusFilter.getItemCount());

                    statusFilter.setSelectedIndex(PluginManagementWindows.STATUS_FILTER_FAILED);
                    assertEquals(1, table.getRowCount());
                    assertEquals("Showing 1 of 4 plugins", countLabel.getText());

                    statusFilter.setSelectedIndex(PluginManagementWindows.STATUS_FILTER_PENDING);
                    assertEquals(1, table.getRowCount());

                    // Combine Python runtime with Failed -> empty state, then clear filters resets both.
                    statusFilter.setSelectedIndex(PluginManagementWindows.STATUS_FILTER_FAILED);
                    runtimeFilter.setSelectedIndex(PluginManagementWindows.RUNTIME_FILTER_PYTHON);
                    assertEquals(0, table.getRowCount());
                    assertTrue(emptyState.isShowingEmpty());

                    emptyState.actionButton().doClick();
                    assertEquals(0, statusFilter.getSelectedIndex());
                    assertEquals(0, runtimeFilter.getSelectedIndex());
                    assertEquals(4, table.getRowCount());
                    assertFalse(emptyState.isShowingEmpty());
                } finally {
                    dialog.dispose();
                }
            });
        }
    }

    @Test
    void multiSelectBatchOperationsAndInlineToggleGuardCoreAndSingleSelectActions() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");
        final PluginLocalization i18n = loadLocalization("META-INF/turboism/i18n/messages.properties", Locale.ENGLISH);
        final List<CorePluginManagement.PluginInfo> catalog = List.of(
                SAMPLE_PLUGINS.get(0),
                SAMPLE_PLUGINS.get(1),
                new CorePluginManagement.PluginInfo(
                        "dev.turboism.extra",
                        "Extra Helper",
                        "2.0.0",
                        "Extra",
                        "ENABLED",
                        "ENABLED",
                        false,
                        Optional.empty(),
                        "workflow",
                        List.of()),
                SAMPLE_PLUGINS.get(2));
        final List<String> singleToggleCalls = java.util.Collections.synchronizedList(new ArrayList<>());
        final List<List<String>> batchDisableCalls = java.util.Collections.synchronizedList(new ArrayList<>());
        final List<List<String>> batchUninstallCalls = java.util.Collections.synchronizedList(new ArrayList<>());
        final CountDownLatch toggleDone = new CountDownLatch(1);
        final CountDownLatch batchDisableDone = new CountDownLatch(1);
        final CountDownLatch batchUninstallDone = new CountDownLatch(1);
        final CorePluginManagement management = new CorePluginManagement() {
            @Override
            public List<PluginInfo> plugins() {
                return catalog;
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
            public OperationResult uninstallBatch(final java.util.Collection<String> pluginIds) {
                batchUninstallCalls.add(List.copyOf(pluginIds));
                batchUninstallDone.countDown();
                return OperationResult.accepted("PLUGIN_BATCH_UNINSTALL_PENDING", "Uninstall batch completed.");
            }

            @Override
            public OperationResult setEnabled(final String id, final boolean enabled) {
                singleToggleCalls.add(id + "=" + enabled);
                toggleDone.countDown();
                return OperationResult.accepted("PLUGIN_HOT_APPLIED", "Applied");
            }

            @Override
            public OperationResult setEnabledBatch(
                    final java.util.Collection<String> pluginIds, final boolean enabled) {
                batchDisableCalls.add(List.copyOf(pluginIds));
                batchDisableDone.countDown();
                return OperationResult.accepted("PLUGIN_BATCH_DISABLE_APPLIED", "Disable batch completed.");
            }
        };

        try (ShellWindowHost host = new ShellWindowHost()) {
            final PluginManagementWindows windows = new PluginManagementWindows(
                    host, i18n, List::of, management, (owner, panel, row, control) -> () -> true);
            final java.util.concurrent.atomic.AtomicReference<List<CorePluginManagement.PluginInfo>> confirmedTargets =
                    new java.util.concurrent.atomic.AtomicReference<>();
            windows.setBatchUninstallConfirmer(targets -> {
                confirmedTargets.set(List.copyOf(targets));
                return true;
            });
            final JDialog[] dialogRef = new JDialog[1];
            SwingUtilities.invokeAndWait(() -> {
                final JDialog dialog = windows.createPluginsDialog();
                dialogRef[0] = dialog;
                final JTable table = (JTable) get(windows, "pluginTable");
                final PluginManagementWindows.PluginTableModel model =
                        (PluginManagementWindows.PluginTableModel) get(windows, "pluginTableModel");
                final JButton enable = (JButton) get(windows, "enableButton");
                final JButton disable = (JButton) get(windows, "disableButton");
                final JButton uninstall = (JButton) get(windows, "uninstallButton");
                final JButton details = (JButton) get(windows, "detailsButton");
                final JButton settings = (JButton) get(windows, "settingsButton");

                model.setPlugins(catalog);
                assertEquals(
                        javax.swing.ListSelectionModel.MULTIPLE_INTERVAL_SELECTION,
                        table.getSelectionModel().getSelectionMode());

                // Multi-select core + 2 enabled + 1 disabled -> Details/Settings disabled; Enable/Disable/Uninstall
                // enabled.
                table.setRowSelectionInterval(0, 3);
                assertFalse(details.isEnabled());
                assertFalse(settings.isEnabled());
                assertTrue(enable.isEnabled());
                assertTrue(disable.isEnabled());
                assertTrue(uninstall.isEnabled());

                // Trigger batch disable -> should only include the 2 enabled non-core plugins.
                disable.doClick();
            });

            try {
                assertTrue(batchDisableDone.await(5, TimeUnit.SECONDS), "batch disable must complete");
                assertEquals(List.of(List.of("dev.turboism.automesh", "dev.turboism.extra")), batchDisableCalls);
                waitForEdt(() -> ((JButton) get(windows, "refreshButton")).isEnabled());

                // Trigger batch uninstall on core + 2 non-core plugins -> core must be filtered out.
                SwingUtilities.invokeAndWait(() -> {
                    final JTable table = (JTable) get(windows, "pluginTable");
                    final JButton uninstall = (JButton) get(windows, "uninstallButton");
                    table.setRowSelectionInterval(0, 2);
                    uninstall.doClick();
                });
                assertTrue(batchUninstallDone.await(5, TimeUnit.SECONDS), "batch uninstall must complete");
                assertEquals(2, confirmedTargets.get().size());
                assertEquals(List.of(List.of("dev.turboism.automesh", "dev.turboism.extra")), batchUninstallCalls);
                waitForEdt(() -> ((JButton) get(windows, "refreshButton")).isEnabled());

                // Inline checkbox toggle on non-core row invokes setEnabled asynchronously; core row is protected.
                SwingUtilities.invokeAndWait(() -> {
                    final PluginManagementWindows.PluginTableModel model =
                            (PluginManagementWindows.PluginTableModel) get(windows, "pluginTableModel");
                    assertFalse(model.isCellEditable(0, PluginManagementWindows.PluginTableModel.COLUMN_ENABLED));
                    assertTrue(model.isCellEditable(1, PluginManagementWindows.PluginTableModel.COLUMN_ENABLED));
                    model.setValueAt(Boolean.FALSE, 1, PluginManagementWindows.PluginTableModel.COLUMN_ENABLED);
                });
                assertTrue(toggleDone.await(5, TimeUnit.SECONDS), "inline toggle must invoke setEnabled");
                assertEquals(List.of("dev.turboism.automesh=false"), singleToggleCalls);
            } finally {
                SwingUtilities.invokeAndWait(() -> {
                    if (dialogRef[0] != null) {
                        dialogRef[0].dispose();
                    }
                });
            }
        }
    }

    @Test
    void enabledCheckboxRendererReflectsBusyTransitions() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing UI test requires a graphical display");
        final PluginLocalization i18n = loadLocalization("META-INF/turboism/i18n/messages.properties", Locale.ENGLISH);
        final List<CorePluginManagement.PluginInfo> catalog = List.of(SAMPLE_PLUGINS.get(0), SAMPLE_PLUGINS.get(1));
        final CountDownLatch toggleEntered = new CountDownLatch(1);
        final CountDownLatch releaseToggle = new CountDownLatch(1);
        final CorePluginManagement management = new CorePluginManagement() {
            @Override
            public List<PluginInfo> plugins() {
                return catalog;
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
                toggleEntered.countDown();
                try {
                    assertTrue(releaseToggle.await(5, TimeUnit.SECONDS));
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
                return OperationResult.accepted("PLUGIN_HOT_APPLIED", "Applied");
            }
        };

        try (ShellWindowHost host = new ShellWindowHost()) {
            final PluginManagementWindows windows = new PluginManagementWindows(
                    host, i18n, List::of, management, (owner, panel, row, control) -> () -> true);
            final JDialog[] dialogRef = new JDialog[1];
            try {
                SwingUtilities.invokeAndWait(() -> {
                    final JDialog dialog = windows.createPluginsDialog();
                    dialogRef[0] = dialog;
                    final JTable table = (JTable) get(windows, "pluginTable");
                    final PluginManagementWindows.PluginTableModel model =
                            (PluginManagementWindows.PluginTableModel) get(windows, "pluginTableModel");
                    model.setPlugins(catalog);

                    final Component idleCoreCell = table.prepareRenderer(
                            table.getCellRenderer(0, PluginManagementWindows.PluginTableModel.COLUMN_ENABLED),
                            0,
                            PluginManagementWindows.PluginTableModel.COLUMN_ENABLED);
                    assertFalse(idleCoreCell.isEnabled(), "core plugin checkbox must always render disabled");
                    final Component idlePluginCell = table.prepareRenderer(
                            table.getCellRenderer(1, PluginManagementWindows.PluginTableModel.COLUMN_ENABLED),
                            1,
                            PluginManagementWindows.PluginTableModel.COLUMN_ENABLED);
                    assertTrue(idlePluginCell.isEnabled(), "non-core plugin checkbox must render enabled when idle");

                    // Trigger an inline toggle so the dialog enters busy state.
                    model.setValueAt(Boolean.FALSE, 1, PluginManagementWindows.PluginTableModel.COLUMN_ENABLED);
                });

                assertTrue(toggleEntered.await(5, TimeUnit.SECONDS), "setEnabled must start on worker");
                SwingUtilities.invokeAndWait(() -> {
                    final JTable table = (JTable) get(windows, "pluginTable");
                    final Component busyPluginCell = table.prepareRenderer(
                            table.getCellRenderer(1, PluginManagementWindows.PluginTableModel.COLUMN_ENABLED),
                            1,
                            PluginManagementWindows.PluginTableModel.COLUMN_ENABLED);
                    assertFalse(busyPluginCell.isEnabled(), "checkbox must render disabled while busy");
                });

                releaseToggle.countDown();
                waitForEdt(() -> ((JButton) get(windows, "refreshButton")).isEnabled());

                SwingUtilities.invokeAndWait(() -> {
                    final JTable table = (JTable) get(windows, "pluginTable");
                    final Component restoredPluginCell = table.prepareRenderer(
                            table.getCellRenderer(1, PluginManagementWindows.PluginTableModel.COLUMN_ENABLED),
                            1,
                            PluginManagementWindows.PluginTableModel.COLUMN_ENABLED);
                    assertTrue(restoredPluginCell.isEnabled(), "checkbox must render enabled after busy clears");
                });
            } finally {
                releaseToggle.countDown();
                SwingUtilities.invokeAndWait(() -> {
                    if (dialogRef[0] != null) {
                        dialogRef[0].dispose();
                    }
                });
            }
        }
    }

    @Test
    void restrictedModeBannerToolbarButtonAndTableStatusReflectPersistedAndSessionStates() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing UI test requires a graphical display");
        final PluginLocalization i18n = loadLocalization("META-INF/turboism/i18n/messages.properties", Locale.ENGLISH);
        final CorePluginManagement.PluginInfo pausedEnabled = new CorePluginManagement.PluginInfo(
                "dev.turboism.paused-enabled",
                "Paused Enabled",
                "1.0.0",
                "Hot-unloaded plugin",
                "DISCOVERED",
                "ENABLED",
                false,
                Optional.empty(),
                "workflow",
                List.of());
        final CorePluginManagement.PluginInfo pausedDisabled = new CorePluginManagement.PluginInfo(
                "dev.turboism.paused-disabled",
                "Paused Disabled",
                "1.0.0",
                "User disabled plugin",
                "DISABLED",
                "DISABLED",
                false,
                Optional.empty(),
                "workflow",
                List.of());
        final CorePluginManagement.PluginInfo stillRunning = new CorePluginManagement.PluginInfo(
                "dev.turboism.still-running",
                "Still Running Hook Plugin",
                "1.0.0",
                "Non-hot-reloadable plugin",
                "ENABLED",
                "ENABLED",
                false,
                Optional.empty(),
                "workflow",
                List.of());

        assertEquals(
                "Paused (Restricted Mode) · After restart: Enabled",
                PluginManagementWindows.formatStatus(i18n, pausedEnabled, true));
        assertEquals(
                "Paused (Restricted Mode) · After restart: Disabled",
                PluginManagementWindows.formatStatus(i18n, pausedDisabled, true));
        assertEquals("Enabled · Restart to isolate", PluginManagementWindows.formatStatus(i18n, stillRunning, true));

        final List<CorePluginManagement.PluginInfo> catalog =
                List.of(SAMPLE_PLUGINS.get(0), pausedEnabled, pausedDisabled, stillRunning);
        final java.util.concurrent.atomic.AtomicReference<CorePluginManagement.RestrictedModeStatus> statusRef =
                new java.util.concurrent.atomic.AtomicReference<>(
                        new CorePluginManagement.RestrictedModeStatus(true, false, true, 1, 1));
        final List<Boolean> toggleCalls = java.util.Collections.synchronizedList(new ArrayList<>());
        final CountDownLatch exitDone = new CountDownLatch(1);
        final CorePluginManagement management = new CorePluginManagement() {
            @Override
            public List<PluginInfo> plugins() {
                return catalog;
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
            public RestrictedModeStatus restrictedModeStatus() {
                return statusRef.get();
            }

            @Override
            public OperationResult setRestrictedMode(final boolean enabled) {
                toggleCalls.add(enabled);
                if (!enabled) {
                    statusRef.set(RestrictedModeStatus.inactive());
                    exitDone.countDown();
                    return OperationResult.accepted(
                            "PLUGIN_RESTRICTED_MODE_DISABLED_APPLIED", "Exited restricted mode.");
                }
                statusRef.set(new RestrictedModeStatus(true, false, true, 1, 1));
                return OperationResult.accepted("PLUGIN_RESTRICTED_MODE_ENABLED_APPLIED", "Entered restricted mode.");
            }
        };

        try (ShellWindowHost host = new ShellWindowHost()) {
            final PluginManagementWindows windows = new PluginManagementWindows(
                    host, i18n, List::of, management, (owner, panel, row, control) -> () -> true);
            final JDialog[] dialogRef = new JDialog[1];
            try {
                SwingUtilities.invokeAndWait(() -> {
                    final JDialog dialog = windows.createPluginsDialog();
                    dialogRef[0] = dialog;
                    final JButton refresh = (JButton) get(windows, "refreshButton");
                    refresh.doClick();
                });

                waitForEdt(() -> ((RestrictedModeBanner) get(windows, "restrictedModeBanner")).isVisible()
                        && ((JButton) get(windows, "refreshButton")).isEnabled());

                SwingUtilities.invokeAndWait(() -> {
                    final RestrictedModeBanner banner = (RestrictedModeBanner) get(windows, "restrictedModeBanner");
                    final JButton toggleButton = (JButton) get(windows, "restrictedModeButton");
                    assertTrue(banner.isVisible(), "banner must be visible in persistent Restricted Mode");
                    assertTrue(
                            banner.titleLabel().getText().contains("Restricted Mode"),
                            "banner title must mention Restricted Mode");
                    assertEquals(
                            "Exit Restricted Mode & Restore",
                            banner.actionButton().getText());
                    assertEquals("Exit Restricted Mode", toggleButton.getText());
                    assertTrue(banner.descriptionArea().getText().contains("Paused: 1"));
                    assertTrue(banner.descriptionArea().getText().contains("Restart required to isolate: 1"));

                    // Clicking the banner action exits Restricted Mode asynchronously.
                    banner.actionButton().doClick();
                });

                assertTrue(exitDone.await(5, TimeUnit.SECONDS), "banner action must call setRestrictedMode(false)");
                assertEquals(List.of(Boolean.FALSE), toggleCalls);
                waitForEdt(() -> !((RestrictedModeBanner) get(windows, "restrictedModeBanner")).isVisible());

                SwingUtilities.invokeAndWait(() -> {
                    final JButton toggleButton = (JButton) get(windows, "restrictedModeButton");
                    assertEquals("Restricted Mode", toggleButton.getText());
                });
            } finally {
                SwingUtilities.invokeAndWait(() -> {
                    if (dialogRef[0] != null) {
                        dialogRef[0].dispose();
                    }
                });
            }
        }
    }

    @Test
    void allSixI18nBundlesDefineRestrictedModeKeys() throws Exception {
        final List<String> requiredKeys = List.of(
                "plugins.restricted-mode.enable",
                "plugins.restricted-mode.enable.tooltip",
                "plugins.restricted-mode.enable.confirm",
                "plugins.restricted-mode.exit",
                "plugins.restricted-mode.exit-short",
                "plugins.restricted-mode.exit.tooltip",
                "plugins.restricted-mode.load-enabled",
                "plugins.restricted-mode.busy.enable",
                "plugins.restricted-mode.busy.exit",
                "plugins.restricted-mode.banner.persisted.title",
                "plugins.restricted-mode.banner.persisted.description",
                "plugins.restricted-mode.banner.session.title",
                "plugins.restricted-mode.banner.session.description",
                "plugins.restricted-mode.banner.counts",
                "plugins.restricted-mode.banner.counts.with-restart",
                "plugins.restricted-mode.banner.restart.title",
                "plugins.restricted-mode.banner.restart.description",
                "plugins.state.restricted-paused",
                "plugins.status.restart-to-isolate",
                "plugins.result.restricted-mode-enabled-applied",
                "plugins.result.restricted-mode-enabled-partial",
                "plugins.result.restricted-mode-enabled-pending",
                "plugins.result.restricted-mode-disabled-applied",
                "plugins.result.restricted-mode-disabled-partial",
                "plugins.result.restricted-mode-disabled-pending");
        for (final String bundle : ALL_BUNDLES) {
            final Properties props = new Properties();
            try (InputStream stream = getClass().getClassLoader().getResourceAsStream(bundle)) {
                assertNotNull(stream, "missing bundle " + bundle);
                try (InputStreamReader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                    props.load(reader);
                }
            }
            for (final String key : requiredKeys) {
                final String value = props.getProperty(key);
                assertNotNull(value, bundle + " missing key " + key);
                assertFalse(value.isBlank(), bundle + " blank value for key " + key);
            }
        }
    }

    private static String collectAllText(final Container root) {
        final StringBuilder out = new StringBuilder();
        collectTextInto(root, out);
        return out.toString();
    }

    private static void collectTextInto(final Component component, final StringBuilder out) {
        if (component instanceof JLabel label && label.getText() != null) {
            out.append(label.getText()).append('\n');
        } else if (component instanceof javax.swing.text.JTextComponent text && text.getText() != null) {
            out.append(text.getText()).append('\n');
        }
        if (component instanceof Container container) {
            for (final Component child : container.getComponents()) {
                collectTextInto(child, out);
            }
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
