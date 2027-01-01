package dev.turboism.shell.market;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.internal.core.CorePluginManagement.OperationResult;
import dev.turboism.internal.core.CorePluginManagement.PluginInfo;
import dev.turboism.pluginmanagement.PendingPluginOperations;
import dev.turboism.pluginmanagement.PluginCatalog;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogArtifact;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogPermission;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogPlugin;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogRelease;
import dev.turboism.pluginmanagement.PluginCatalogClient;
import dev.turboism.pluginmanagement.PluginCatalogStateStore;
import dev.turboism.pluginmanagement.PluginCatalogVerifier;
import dev.turboism.pluginmanagement.PluginMarketService;
import dev.turboism.pluginmanagement.RuntimePluginManagementService;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.shell.shared.ActionFeedback;
import dev.turboism.shell.shared.BulkUpdatePreviewDialog;
import dev.turboism.shell.shared.ShellResultLocalizerTest;
import dev.turboism.test.plugin.FakePluginContext;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JEditorPane;
import javax.swing.JLabel;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PluginMarketWindowAsyncTest {
    @TempDir
    Path home;

    @Test
    void tableAndStatisticsUseSnapshotWithoutReadingPluginsOnEdt() throws Exception {
        final AtomicInteger reads = new AtomicInteger();
        try (var management = new RuntimePluginManagementService(home, Optional::empty, () -> {
            assertFalse(SwingUtilities.isEventDispatchThread());
            reads.incrementAndGet();
            return List.of();
        })) {
            final PluginMarketService market = management.marketService();
            final var catalog =
                    new PluginCatalog(PluginCatalog.FORMAT, 2, 1, Instant.now(), "0".repeat(64), "test-key", List.of());
            final var snapshot = market.snapshot(catalog).toCompletableFuture().get(5, TimeUnit.SECONDS);
            final var window = new PluginMarketWindow(localization(), market, management, Locale.ENGLISH);
            SwingUtilities.invokeAndWait(() -> {
                final var model = window.new MarketTableModel();
                set(window, "tableModel", model);
                set(window, "pluginStatsLabel", new JLabel());
                set(window, "table", new JTable(model));
                model.setSnapshot(snapshot);
                for (int i = 0; i < 29; i++) invoke(window, "updateStatsLabel");
                assertEquals(0, model.getRowCount());
            });
            assertEquals(1, reads.get(), "rendering and filter statistics must not rescan local plugins");
        }
    }

    @Test
    void rejectedOperationFormatsFailureViaActionFeedbackInsteadOfClaimingRestartWillApplyIt() throws Exception {
        try (var management = new RuntimePluginManagementService(home, Optional::empty, List::of)) {
            final PluginLocalization i18n = localization();
            final var window = new PluginMarketWindow(i18n, management.marketService(), management, Locale.ENGLISH);
            final ActionFeedback feedback = new ActionFeedback(i18n);
            SwingUtilities.invokeAndWait(() -> {
                set(window, "actionFeedback", feedback);
                invoke(
                        window,
                        "handleOperationResult",
                        OperationResult.class,
                        OperationResult.rejected("PLUGIN_DOWNLOAD_FAILED", "Read timed out"));
                assertTrue(feedback.statusText().contains("updates.error.timeout"));
                assertFalse(feedback.statusText().contains("restart-required"));
            });
        }
    }

    @Test
    void versionSelectorUpdatesPrimaryButtonForRollbackAndUninstalledPluginLoadsRemoteReadme() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");
        final List<PluginInfo> installed = List.of(new PluginInfo(
                "dev.turboism.multi",
                "Multi Plugin",
                "1.2.0",
                "",
                "ENABLED",
                "ENABLED",
                false,
                Optional.empty(),
                "workflow",
                List.of()));
        final String remoteMarkdown = "# Fresh Remote README\n\nLoaded before install.";
        final PluginCatalogClient remoteClient = new PluginCatalogClient(
                PluginCatalogClient.CATALOG_URI, PluginCatalogClient.SIGNATURE_URI, Duration.ofSeconds(5), uri -> {
                    if (uri.toString().contains("dev.turboism.fresh")
                            && uri.toString().endsWith("/README.md")) {
                        return new HttpURLConnection(uri.toURL()) {
                            @Override
                            public void disconnect() {}

                            @Override
                            public boolean usingProxy() {
                                return false;
                            }

                            @Override
                            public void connect() {}

                            @Override
                            public int getResponseCode() {
                                return 200;
                            }

                            @Override
                            public InputStream getInputStream() {
                                return new ByteArrayInputStream(remoteMarkdown.getBytes(StandardCharsets.UTF_8));
                            }
                        };
                    }
                    throw new IOException("Offline");
                });
        final CatalogPlugin multi = new CatalogPlugin(
                "dev.turboism.multi",
                "multi",
                "Multi Plugin",
                "Multi summary",
                "official",
                "Turboism",
                "MIT",
                "https://github.com/turboism/multi",
                "https://github.com/turboism/multi/issues",
                Map.of(),
                List.of(release("1.0.0"), release("1.2.0"), release("1.1.0")));
        final CatalogPlugin fresh = new CatalogPlugin(
                "dev.turboism.fresh",
                "fresh",
                "Fresh Plugin",
                "Fresh catalog summary fallback",
                "third-party",
                "Community",
                "MIT",
                "https://github.com/turboism/fresh",
                "https://github.com/turboism/fresh/issues",
                Map.of(),
                List.of(release("1.0.0")));
        final PluginCatalog catalog = new PluginCatalog(
                PluginCatalog.FORMAT, 2, 3L, Instant.now(), "0".repeat(64), "test-key", List.of(multi, fresh));

        try (var mgmt = new RuntimePluginManagementService(home, Optional::empty, () -> installed);
                var market = new PluginMarketService(
                        home,
                        remoteClient,
                        new PluginCatalogVerifier(),
                        new PluginCatalogStateStore(home),
                        new PendingPluginOperations(home),
                        mgmt,
                        Optional::empty,
                        dev.turboism.core.FrameworkBuildInfo.current().apiVersion(),
                        ignored -> {})) {
            final var snap = market.snapshot(catalog).toCompletableFuture().get(5, TimeUnit.SECONDS);
            final var window = new PluginMarketWindow(localization(), market, mgmt, Locale.ENGLISH);
            final JDialog[] dialogRef = new JDialog[1];
            try {
                SwingUtilities.invokeAndWait(() -> {
                    dialogRef[0] = (JDialog) invokeReturn(window, "createDialog");
                    final var model = get(window, "tableModel");
                    invoke(model, "setSnapshot", PluginMarketService.MarketSnapshot.class, snap);
                    set(window, "snapshot", snap);
                    invoke(window, "updateDetailPane", CatalogPlugin.class, multi);

                    final JComboBox<?> selector = findByName(dialogRef[0], "market.version.selector", JComboBox.class);
                    final JButton primary = findByName(dialogRef[0], "market.action.primary", JButton.class);
                    assertEquals(3, selector.getItemCount(), "All 3 compatible releases must appear in selector");
                    // Default selected is newest (1.2.0 == installed): button disabled with installed label.
                    assertFalse(primary.isEnabled());
                    assertEquals("market.state.installed", primary.getText());

                    // Selecting older release 1.1.0 switches button to enabled Roll Back.
                    selector.setSelectedIndex(1);
                    final JButton rollbackPrimary = findByName(dialogRef[0], "market.action.primary", JButton.class);
                    assertTrue(rollbackPrimary.isEnabled());
                    assertEquals("market.action.rollback", rollbackPrimary.getText());

                    // Switching to uninstalled plugin loads remote README without requiring installedVersion.
                    invoke(window, "updateDetailPane", CatalogPlugin.class, fresh);
                });

                // Wait for remote README to arrive on EDT.
                final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                final String[] readmeText = new String[1];
                while (System.nanoTime() < deadline) {
                    SwingUtilities.invokeAndWait(() -> {
                        final JEditorPane pane = (JEditorPane) get(window, "readmePane");
                        readmeText[0] = pane.getText();
                    });
                    if (readmeText[0] != null && readmeText[0].contains("Fresh Remote README")) {
                        break;
                    }
                    Thread.sleep(25);
                }
                assertTrue(
                        readmeText[0] != null && readmeText[0].contains("Fresh Remote README"),
                        "Expected remote README to render for uninstalled plugin, got: " + readmeText[0]);
            } finally {
                window.close();
                if (dialogRef[0] != null) {
                    SwingUtilities.invokeAndWait(() -> dialogRef[0].dispose());
                }
            }
        }
    }

    @Test
    void sequentialOperationQueueExecutesInOrderAndCancelsPendingItems() throws Exception {
        try (var management = new RuntimePluginManagementService(home, Optional::empty, List::of)) {
            final PluginLocalization i18n = localization();
            final var window = new PluginMarketWindow(i18n, management.marketService(), management, Locale.ENGLISH);
            final ActionFeedback feedback = new ActionFeedback(i18n);
            final CompletableFuture<OperationResult> firstFuture = new CompletableFuture<>();
            final List<String> started = new ArrayList<>();
            final CountDownLatch secondStarted = new CountDownLatch(1);
            final CatalogPlugin p1 = new CatalogPlugin(
                    "dev.turboism.q1",
                    "q1",
                    "Q1",
                    "",
                    "official",
                    "T",
                    "MIT",
                    "",
                    "",
                    Map.of(),
                    List.of(release("1.0.0")));
            final CatalogPlugin p2 = new CatalogPlugin(
                    "dev.turboism.q2",
                    "q2",
                    "Q2",
                    "",
                    "official",
                    "T",
                    "MIT",
                    "",
                    "",
                    Map.of(),
                    List.of(release("1.0.0")));
            final CatalogPlugin p3 = new CatalogPlugin(
                    "dev.turboism.q3",
                    "q3",
                    "Q3",
                    "",
                    "official",
                    "T",
                    "MIT",
                    "",
                    "",
                    Map.of(),
                    List.of(release("1.0.0")));

            SwingUtilities.invokeAndWait(() -> {
                set(window, "actionFeedback", feedback);
                invokeRunOperation(window, p1, () -> {
                    started.add("q1");
                    return firstFuture;
                });
                invokeRunOperation(window, p2, () -> {
                    started.add("q2");
                    secondStarted.countDown();
                    return CompletableFuture.completedFuture(OperationResult.accepted("OK", "ok"));
                });
                invokeRunOperation(window, p3, () -> {
                    started.add("q3");
                    return CompletableFuture.completedFuture(OperationResult.accepted("OK", "ok"));
                });
                assertEquals(List.of("q1"), started, "Only first operation should start immediately");
                assertEquals(2, window.queuedOperationCount(), "Remaining two operations must be queued");

                // Cancel pending operations while q1 is in flight.
                window.cancelAllQueuedOperations();
                assertEquals(0, window.queuedOperationCount());
            });

            firstFuture.complete(OperationResult.accepted("OK", "ok"));
            SwingUtilities.invokeAndWait(() -> {});
            assertEquals(List.of("q1"), started, "Cancelled pending operations must never execute");
            assertFalse(secondStarted.await(50, TimeUnit.MILLISECONDS));
        }
    }

    @Test
    void detailEmptyStateMachineDistinguishesLoadingFailureNoSelectionAndFilterEmpty() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");
        final CatalogPlugin sample = new CatalogPlugin(
                "dev.turboism.sample",
                "sample",
                "Sample Plugin",
                "Sample summary",
                "official",
                "Turboism",
                "MIT",
                "https://github.com/turboism/sample",
                "https://github.com/turboism/sample/issues",
                Map.of(),
                List.of(release("1.0.0")));
        final PluginCatalog catalog = new PluginCatalog(
                PluginCatalog.FORMAT, 2, 1L, Instant.now(), "0".repeat(64), "test-key", List.of(sample));
        try (var mgmt = new RuntimePluginManagementService(home, Optional::empty, List::of)) {
            final var market = mgmt.marketService();
            final var snap = market.snapshot(catalog).toCompletableFuture().get(5, TimeUnit.SECONDS);
            final var window = new PluginMarketWindow(localization(), market, mgmt, Locale.ENGLISH);
            final JDialog[] dialogRef = new JDialog[1];
            try {
                SwingUtilities.invokeAndWait(() -> {
                    dialogRef[0] = (JDialog) invokeReturn(window, "createDialog");

                    // 1. Loading state
                    set(window, "catalogLoading", true);
                    set(window, "catalogLoadFailed", false);
                    set(window, "snapshot", null);
                    invoke(window, "updateDetailPane", CatalogPlugin.class, null);
                    assertEquals(PluginMarketWindow.DetailEmptyState.LOADING, window.resolveDetailEmptyState());
                    final JLabel loadingLabel = findByName(dialogRef[0], "market.detail.empty-state", JLabel.class);
                    assertEquals("market.status.loading", loadingLabel.getText());

                    // 2. Load failed state with retry button
                    set(window, "catalogLoading", false);
                    set(window, "catalogLoadFailed", true);
                    set(window, "catalogLoadErrorDetail", "offline");
                    invoke(window, "updateDetailPane", CatalogPlugin.class, null);
                    assertEquals(PluginMarketWindow.DetailEmptyState.LOAD_FAILED, window.resolveDetailEmptyState());
                    final JLabel errorLabel = findByName(dialogRef[0], "market.detail.empty-state", JLabel.class);
                    final JButton retryBtn = findByName(dialogRef[0], "market.detail.retry", JButton.class);
                    assertEquals("market.status.error", errorLabel.getText());
                    assertTrue(retryBtn != null && "updates.install.retry".equals(retryBtn.getText()));

                    // 3. Loaded with visible rows but no selection -> market.status.select-plugin
                    set(window, "catalogLoadFailed", false);
                    final var model = get(window, "tableModel");
                    invoke(model, "setSnapshot", PluginMarketService.MarketSnapshot.class, snap);
                    set(window, "snapshot", snap);
                    final JTable table = (JTable) get(window, "table");
                    table.clearSelection();
                    invoke(window, "updateDetailPane", CatalogPlugin.class, null);
                    assertEquals(PluginMarketWindow.DetailEmptyState.NO_SELECTION, window.resolveDetailEmptyState());
                    final JLabel selectLabel = findByName(dialogRef[0], "market.detail.empty-state", JLabel.class);
                    assertEquals("market.status.select-plugin", selectLabel.getText());

                    // 4. Filter yields 0 rows -> market.status.empty
                    final javax.swing.JTextField search = (javax.swing.JTextField) get(window, "searchField");
                    search.setText("nonexistent-filter-xyz");
                    assertEquals(0, table.getRowCount());
                    assertEquals(PluginMarketWindow.DetailEmptyState.FILTER_EMPTY, window.resolveDetailEmptyState());
                    final JLabel emptyLabel = findByName(dialogRef[0], "market.detail.empty-state", JLabel.class);
                    assertEquals("market.status.empty", emptyLabel.getText());

                    // Confirm dialog options use market.permission.confirm.continue and common.cancel
                    final Object[] options = window.permissionConfirmOptions();
                    assertEquals(2, options.length);
                    assertEquals("market.permission.confirm.continue", options[0]);
                    assertEquals("common.cancel", options[1]);
                });
            } finally {
                window.close();
                if (dialogRef[0] != null) {
                    SwingUtilities.invokeAndWait(() -> dialogRef[0].dispose());
                }
            }
        }
    }

    @Test
    void detailPaneDisplaysStructuredPermissionsBeforeInstallAndDiscardsStaleRemoteReadme() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");
        final CountDownLatch slowStarted = new CountDownLatch(1);
        final CountDownLatch releaseSlow = new CountDownLatch(1);
        final PluginCatalogClient client = new PluginCatalogClient(
                PluginCatalogClient.CATALOG_URI, PluginCatalogClient.SIGNATURE_URI, Duration.ofSeconds(5), uri -> {
                    final String path = uri.getPath();
                    if (path.contains("dev.turboism.slow")) {
                        slowStarted.countDown();
                        try {
                            releaseSlow.await(5, TimeUnit.SECONDS);
                        } catch (InterruptedException ignored) {
                            Thread.currentThread().interrupt();
                        }
                        return simpleHttpResponse(uri, 200, "# Stale Slow README");
                    }
                    if (path.contains("dev.turboism.fast")) {
                        return simpleHttpResponse(uri, 200, "# Fast Selected README");
                    }
                    return simpleHttpResponse(uri, 404, "");
                });
        final CatalogRelease thirdPartyRelease = new CatalogRelease(
                "1.0.0",
                "stable",
                "active",
                Instant.parse("2026-10-13T10:00:00Z"),
                "workflow",
                List.of("test"),
                "[0.1.0,2.0.0)",
                false,
                List.of(),
                List.of("windows-x64"),
                List.of(),
                List.of(
                        new CatalogPermission("turboism.process.run", "application", "Run CLI"),
                        new CatalogPermission("turboism.file.read", "user", "Read config")),
                "https://github.com/turboism/test/releases/tag/v1.0.0",
                Optional.empty(),
                new CatalogArtifact(
                        "application/java-archive",
                        "third-1.0.0.jar",
                        "https://github.com/turboism/test/releases/download/v1.0.0/third-1.0.0.jar",
                        "0".repeat(64),
                        "1".repeat(64),
                        1024L),
                true);
        final CatalogRelease noPermRelease = new CatalogRelease(
                "1.0.0",
                "stable",
                "active",
                Instant.parse("2026-10-13T10:00:00Z"),
                "workflow",
                List.of("test"),
                "[0.1.0,2.0.0)",
                false,
                List.of(),
                List.of("windows-x64"),
                List.of(),
                List.of(),
                "https://github.com/turboism/test/releases/tag/v1.0.0",
                Optional.empty(),
                new CatalogArtifact(
                        "application/java-archive",
                        "noperm-1.0.0.jar",
                        "https://github.com/turboism/test/releases/download/v1.0.0/noperm-1.0.0.jar",
                        "0".repeat(64),
                        "1".repeat(64),
                        1024L),
                true);
        final CatalogPlugin thirdParty = new CatalogPlugin(
                "dev.turboism.slow",
                "slow",
                "Third Party Plugin",
                "Third party summary",
                "third-party",
                "Community",
                "MIT",
                "https://github.com/turboism/slow",
                "https://github.com/turboism/slow/issues",
                Map.of(),
                List.of(thirdPartyRelease));
        final CatalogPlugin official = new CatalogPlugin(
                "dev.turboism.fast",
                "fast",
                "Official Plugin",
                "Official summary",
                "official",
                "Turboism",
                "MIT",
                "https://github.com/turboism/fast",
                "https://github.com/turboism/fast/issues",
                Map.of(),
                List.of(release("1.0.0")));
        final CatalogPlugin emptyPerms = new CatalogPlugin(
                "dev.turboism.noperm",
                "noperm",
                "No Perm Plugin",
                "No perm summary",
                "third-party",
                "Community",
                "MIT",
                "https://github.com/turboism/noperm",
                "https://github.com/turboism/noperm/issues",
                Map.of(),
                List.of(noPermRelease));
        final PluginCatalog catalog = new PluginCatalog(
                PluginCatalog.FORMAT,
                2,
                5L,
                Instant.now(),
                "0".repeat(64),
                "test-key",
                List.of(thirdParty, official, emptyPerms));

        try (var mgmt = new RuntimePluginManagementService(home, Optional::empty, List::of);
                var market = new PluginMarketService(
                        home,
                        client,
                        new PluginCatalogVerifier(),
                        new PluginCatalogStateStore(home),
                        new PendingPluginOperations(home),
                        mgmt,
                        Optional::empty,
                        dev.turboism.core.FrameworkBuildInfo.current().apiVersion(),
                        ignored -> {})) {
            final var snap = market.snapshot(catalog).toCompletableFuture().get(5, TimeUnit.SECONDS);
            final var window = new PluginMarketWindow(localization(), market, mgmt, Locale.ENGLISH);
            final JDialog[] dialogRef = new JDialog[1];
            try {
                SwingUtilities.invokeAndWait(() -> {
                    dialogRef[0] = (JDialog) invokeReturn(window, "createDialog");
                    final var model = get(window, "tableModel");
                    invoke(model, "setSnapshot", PluginMarketService.MarketSnapshot.class, snap);
                    set(window, "snapshot", snap);

                    // Empty permissions plugin shows no-permissions hint
                    invoke(window, "updateDetailPane", CatalogPlugin.class, emptyPerms);
                    assertTrue(findByName(dialogRef[0], "market.detail.permissions.empty", JLabel.class) != null);

                    // Third-party plugin expands permissions immediately with high-risk badge
                    invoke(window, "updateDetailPane", CatalogPlugin.class, thirdParty);
                    final JEditorPane thirdPartyPerms =
                            findByName(dialogRef[0], "market.detail.permissions.list", JEditorPane.class);
                    assertTrue(thirdPartyPerms != null);
                    assertTrue(thirdPartyPerms.getText().contains("turboism.process.run"));
                    assertTrue(findByName(dialogRef[0], "market.detail.permissions.high-badge", JLabel.class) != null);
                });

                assertTrue(slowStarted.await(5, TimeUnit.SECONDS));

                // Switch rapidly to official plugin while thirdParty's README is still in flight
                SwingUtilities.invokeAndWait(() -> {
                    invoke(window, "updateDetailPane", CatalogPlugin.class, official);
                    // Official plugin starts collapsed with compact toggle button
                    final JButton toggle = findByName(dialogRef[0], "market.detail.permissions.toggle", JButton.class);
                    assertTrue(toggle != null);
                    assertEquals(null, findByName(dialogRef[0], "market.detail.permissions.list", JEditorPane.class));
                    toggle.doClick();
                    assertTrue(findByName(dialogRef[0], "market.detail.permissions.list", JEditorPane.class) != null);
                });

                // Release slow response after switching; detailGeneration must discard it
                releaseSlow.countDown();
                final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                final String[] readmeText = new String[1];
                while (System.nanoTime() < deadline) {
                    SwingUtilities.invokeAndWait(() -> {
                        final JEditorPane pane = (JEditorPane) get(window, "readmePane");
                        readmeText[0] = pane.getText();
                    });
                    if (readmeText[0] != null && readmeText[0].contains("Fast Selected README")) {
                        break;
                    }
                    Thread.sleep(25);
                }
                assertTrue(readmeText[0] != null && readmeText[0].contains("Fast Selected README"));
                assertFalse(readmeText[0].contains("Stale Slow README"));
            } finally {
                releaseSlow.countDown();
                window.close();
                if (dialogRef[0] != null) {
                    SwingUtilities.invokeAndWait(() -> dialogRef[0].dispose());
                }
            }
        }
    }

    private static HttpURLConnection simpleHttpResponse(final java.net.URI uri, final int status, final String body)
            throws IOException {
        final byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        return new HttpURLConnection(uri.toURL()) {
            @Override
            public void disconnect() {}

            @Override
            public boolean usingProxy() {
                return false;
            }

            @Override
            public void connect() {}

            @Override
            public int getResponseCode() {
                return status;
            }

            @Override
            public InputStream getInputStream() {
                return new ByteArrayInputStream(bytes);
            }

            @Override
            public InputStream getErrorStream() {
                return new ByteArrayInputStream(bytes);
            }
        };
    }

    private static CatalogRelease release(final String version) {
        return new CatalogRelease(
                version,
                "stable",
                "active",
                Instant.parse("2026-10-13T10:00:00Z"),
                "workflow",
                List.of("test"),
                "[0.1.0,2.0.0)",
                false,
                List.of(),
                List.of("windows-x64"),
                List.of(),
                List.of(new CatalogPermission("turboism.file.read", "application", "Read")),
                "https://github.com/turboism/test/releases/tag/v" + version,
                Optional.empty(),
                new CatalogArtifact(
                        "application/java-archive",
                        "test-" + version + ".jar",
                        "https://github.com/turboism/test/releases/download/v" + version + "/test-" + version + ".jar",
                        "0".repeat(64),
                        "1".repeat(64),
                        1024L),
                true);
    }

    private static void invokeRunOperation(
            final PluginMarketWindow window,
            final CatalogPlugin plugin,
            final java.util.function.Supplier<java.util.concurrent.CompletionStage<OperationResult>> action) {
        try {
            final Method m = PluginMarketWindow.class.getDeclaredMethod(
                    "runOperation", CatalogPlugin.class, java.util.function.Supplier.class, Runnable.class);
            m.setAccessible(true);
            m.invoke(window, plugin, action, (Runnable) () -> {});
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }

    @Test
    void pythonIncompatibilityRendersLocalizedGuidanceBannerAndEventDrivenRecheck() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");
        final PluginLocalization zh = ShellResultLocalizerTest.loadLocalizationForTest(
                "META-INF/turboism/i18n/messages_zh_Hans.properties", Locale.forLanguageTag("zh-Hans"));
        final CatalogRelease pyRelease = new CatalogRelease(
                "1.0.0",
                "stable",
                "Python automation release",
                Instant.parse("2026-10-13T10:00:00Z"),
                "workflow",
                List.of("python"),
                "[0.1.0,2.0.0)",
                false,
                List.of(),
                List.of("windows-x64", "macos-arm64", "linux-x64"),
                List.of(),
                List.of(),
                "https://github.com/turboism/pytool/releases/tag/v1.0.0",
                Optional.empty(),
                new CatalogArtifact(
                        "application/zip",
                        "pytool-1.0.0.zip",
                        "https://example.invalid/py.zip",
                        "0".repeat(64),
                        "1".repeat(64),
                        1024L),
                false,
                "python",
                Optional.of(">=3.11"));
        final CatalogPlugin pyPlugin = new CatalogPlugin(
                "dev.turboism.pytool",
                "pytool",
                "Python Tool",
                "Python automation plugin",
                "official",
                "Turboism",
                "MIT",
                "https://github.com/turboism/pytool",
                "https://github.com/turboism/pytool/issues",
                Map.of(),
                List.of(pyRelease));
        final PluginCatalog catalog = new PluginCatalog(
                PluginCatalog.FORMAT, 2, 1L, Instant.now(), "0".repeat(64), "test-key", List.of(pyPlugin));
        final var pyDetail = new dev.turboism.pluginmanagement.PluginReleaseCompatibility.CompatibilityDetail(
                dev.turboism.pluginmanagement.PluginReleaseCompatibility.Rejection.PYTHON_VERSION,
                dev.turboism.script.host.PythonInterpreterPreflight.CODE_RUNTIME_UNAVAILABLE,
                Optional.of(">=3.11"),
                Optional.empty(),
                Optional.empty());
        final var incompatibleStatus = new PluginMarketService.PluginMarketStatus(
                PluginMarketService.StatusType.INCOMPATIBLE,
                Optional.empty(),
                Optional.of(pyRelease),
                Optional.of("Raw English python not found"),
                List.of(),
                Optional.of(pyDetail));
        final var snap =
                new PluginMarketService.MarketSnapshot(catalog, List.of(), Map.of(pyPlugin.id(), incompatibleStatus));

        try (var mgmt = new RuntimePluginManagementService(home, Optional::empty, List::of)) {
            final var window = new PluginMarketWindow(zh, mgmt.marketService(), mgmt, Locale.forLanguageTag("zh-Hans"));
            final JDialog[] dialogRef = new JDialog[1];
            try {
                SwingUtilities.invokeAndWait(() -> {
                    dialogRef[0] = (JDialog) invokeReturn(window, "createDialog");
                    final var model = get(window, "tableModel");
                    invoke(model, "setSnapshot", PluginMarketService.MarketSnapshot.class, snap);
                    set(window, "snapshot", snap);
                    set(window, "selectedPlugin", pyPlugin);
                    invoke(window, "updateDetailPane", CatalogPlugin.class, pyPlugin);

                    final var banner = findByName(dialogRef[0], "market.python.guidance.banner", Component.class);
                    assertTrue(banner != null, "Python guidance banner must render for PYTHON_VERSION rejection");
                    final javax.swing.text.JTextComponent reason = findByName(
                            dialogRef[0], "market.python.guidance.reason", javax.swing.text.JTextComponent.class);
                    final javax.swing.text.JTextComponent paths = findByName(
                            dialogRef[0], "market.python.guidance.paths", javax.swing.text.JTextComponent.class);
                    final JButton guideBtn = findByName(dialogRef[0], "market.action.python-guide", JButton.class);
                    final JButton recheckBtn = findByName(dialogRef[0], "market.action.recheck-python", JButton.class);

                    assertTrue(reason != null && reason.getText().contains(">=3.11"));
                    assertFalse(reason.getText().contains("Raw English"));
                    assertTrue(paths != null && paths.getText().contains("TURBOISM_PYTHON_EXECUTABLE"));
                    assertTrue(paths.getText().contains("python/runtime/"));
                    assertTrue(guideBtn != null && guideBtn.isEnabled());
                    assertTrue(recheckBtn != null && recheckBtn.isEnabled());
                    assertEquals(zh.text("market.action.recheck-python"), recheckBtn.getText());

                    // Verify cancellation uses neutral idle tone
                    final ActionFeedback feedback = (ActionFeedback) get(window, "actionFeedback");
                    invoke(
                            window,
                            "handleOperationResult",
                            OperationResult.class,
                            OperationResult.rejected("PLUGIN_DOWNLOAD_CANCELLED", "Download cancelled"));
                    assertTrue(feedback.isIdleTone(), "Download cancellation must use neutral idle tone");
                    assertFalse(feedback.isErrorTone());
                    assertEquals(zh.text("market.status.cancelled"), feedback.statusText());

                    // Trigger event-driven Re-check Python button
                    recheckBtn.doClick();
                });

                final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                final String[] status = new String[1];
                while (System.nanoTime() < deadline) {
                    SwingUtilities.invokeAndWait(() -> {
                        final ActionFeedback feedback = (ActionFeedback) get(window, "actionFeedback");
                        status[0] = feedback.statusText();
                    });
                    if (zh.text("market.python.recheck-complete").equals(status[0])) {
                        break;
                    }
                    Thread.sleep(25);
                }
                assertEquals(
                        zh.text("market.python.recheck-complete"),
                        status[0],
                        "Re-check Python should refresh snapshot and report localized completion");
            } finally {
                window.close();
                if (dialogRef[0] != null) {
                    SwingUtilities.invokeAndWait(() -> dialogRef[0].dispose());
                }
            }
        }
    }

    @Test
    void marketDependencyOrchestrationConfirmsOnceInstallsInTopologicalOrderAndAbortsOnPrerequisiteFailure()
            throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");
        final PluginLocalization en = ShellResultLocalizerTest.loadLocalizationForTest(
                "META-INF/turboism/i18n/messages.properties", Locale.ENGLISH);

        // Build two valid plugin JARs: recent-preview (dependency) and recent-project-board (target)
        final byte[] depJar = buildMinimalJar("dev.turboism.plugin.recent-preview", "1.0.0", List.of());
        final byte[] targetJar = buildMinimalJar(
                "dev.turboism.plugin.recent-project-board",
                "1.0.0",
                List.of(
                        "{\"id\":\"dev.turboism.plugin.recent-preview\",\"type\":\"required\",\"version\":\"[1.0.0,2.0.0)\"}"));
        final var preparer = new dev.turboism.distribution.LocalPluginJarPreparer();
        final var depPrep = (dev.turboism.distribution.LocalPluginJarPreparer.Prepared) preparer.prepare(
                java.nio.file.Files.write(home.resolve("dep-src.jar"), depJar), home.resolve("prep-dep"));
        final var targetPrep = (dev.turboism.distribution.LocalPluginJarPreparer.Prepared) preparer.prepare(
                java.nio.file.Files.write(home.resolve("target-src.jar"), targetJar), home.resolve("prep-target"));

        final String depUrl =
                "https://github.com/turboism/recent-preview/releases/download/v1.0.0/recent-preview-1.0.0.jar";
        final String targetUrl =
                "https://github.com/turboism/recent-project-board/releases/download/v1.0.0/recent-project-board-1.0.0.jar";

        final CatalogRelease depRelease = new CatalogRelease(
                "1.0.0",
                "stable",
                "active",
                Instant.parse("2026-10-13T10:00:00Z"),
                "workflow",
                List.of("preview"),
                "[0.67.0,1.0.0)",
                false,
                List.of(),
                List.of("windows-x64", "linux-x64", "macos-arm64"),
                List.of(),
                List.of(),
                "https://github.com/turboism/recent-preview/releases/tag/v1.0.0",
                Optional.empty(),
                new CatalogArtifact(
                        "application/java-archive",
                        "recent-preview-1.0.0.jar",
                        depUrl,
                        depPrep.value().jarSha256(),
                        depPrep.value().descriptorSha256(),
                        depJar.length),
                false);
        final CatalogRelease targetRelease = new CatalogRelease(
                "1.0.0",
                "stable",
                "active",
                Instant.parse("2026-10-13T10:00:00Z"),
                "workflow",
                List.of("board"),
                "[0.67.0,1.0.0)",
                false,
                List.of(),
                List.of("windows-x64", "linux-x64", "macos-arm64"),
                List.of(new dev.turboism.pluginmanagement.PluginCatalog.CatalogDependency(
                        "dev.turboism.plugin.recent-preview", "[1.0.0,2.0.0)", "required", "before", Optional.empty())),
                List.of(),
                "https://github.com/turboism/recent-project-board/releases/tag/v1.0.0",
                Optional.empty(),
                new CatalogArtifact(
                        "application/java-archive",
                        "recent-project-board-1.0.0.jar",
                        targetUrl,
                        targetPrep.value().jarSha256(),
                        targetPrep.value().descriptorSha256(),
                        targetJar.length),
                false);

        final CatalogPlugin depPlugin = new CatalogPlugin(
                "dev.turboism.plugin.recent-preview",
                "recent-preview",
                "Recent Preview",
                "Preview dependency",
                "official",
                "Turboism",
                "MIT",
                "https://github.com/turboism/recent-preview",
                "https://github.com/turboism/recent-preview/issues",
                Map.of(),
                List.of(depRelease));
        final CatalogPlugin targetPlugin = new CatalogPlugin(
                "dev.turboism.plugin.recent-project-board",
                "recent-project-board",
                "Recent Project Board",
                "Board plugin",
                "official",
                "Turboism",
                "MIT",
                "https://github.com/turboism/recent-project-board",
                "https://github.com/turboism/recent-project-board/issues",
                Map.of(),
                List.of(targetRelease));
        final PluginCatalog catalog = new PluginCatalog(
                PluginCatalog.FORMAT,
                2,
                1L,
                Instant.now(),
                "0".repeat(64),
                "test-key",
                List.of(depPlugin, targetPlugin));

        // --- Scenario A: Happy path confirms once and downloads dep before target ---
        final java.util.List<String> requestedUrls =
                java.util.Collections.synchronizedList(new java.util.ArrayList<>());
        final java.util.concurrent.atomic.AtomicBoolean failDepDownload =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        final PluginCatalogClient client = new PluginCatalogClient(
                PluginCatalogClient.CATALOG_URI, PluginCatalogClient.SIGNATURE_URI, Duration.ofSeconds(5), uri -> {
                    requestedUrls.add(uri.toString());
                    if (uri.toString().equals(depUrl)) {
                        if (failDepDownload.get()) {
                            return simpleHttpResponse(uri, 500, "Server error");
                        }
                        return binaryHttpResponse(uri, depJar);
                    }
                    if (uri.toString().equals(targetUrl)) {
                        return binaryHttpResponse(uri, targetJar);
                    }
                    return simpleHttpResponse(uri, 404, "Not found");
                });

        final Path happyHome = home.resolve("happy");
        final PendingPluginOperations happyPending = new PendingPluginOperations(happyHome);
        try (var mgmt = new RuntimePluginManagementService(happyHome, Optional::empty, List::of);
                var market = new PluginMarketService(
                        happyHome,
                        client,
                        new PluginCatalogVerifier(),
                        new PluginCatalogStateStore(happyHome),
                        happyPending,
                        mgmt,
                        Optional::empty,
                        dev.turboism.core.FrameworkBuildInfo.current().apiVersion(),
                        ignored -> {})) {
            final var snap = market.snapshot(catalog).toCompletableFuture().get(5, TimeUnit.SECONDS);
            final var window = new PluginMarketWindow(en, market, mgmt, Locale.ENGLISH);
            final java.util.concurrent.atomic.AtomicInteger confirmCount =
                    new java.util.concurrent.atomic.AtomicInteger();
            final java.util.List<String> confirmedDeps = new java.util.ArrayList<>();
            window.setDependencyInstallConfirmer((target, plan) -> {
                confirmCount.incrementAndGet();
                for (final var step : plan.dependencySteps()) {
                    confirmedDeps.add(step.plugin().id());
                }
                return true;
            });
            final JDialog[] dialogRef = new JDialog[1];
            try {
                SwingUtilities.invokeAndWait(() -> {
                    dialogRef[0] = (JDialog) invokeReturn(window, "createDialog");
                    final var model = get(window, "tableModel");
                    invoke(model, "setSnapshot", PluginMarketService.MarketSnapshot.class, snap);
                    set(window, "snapshot", snap);
                    invokeStartInstall(window, targetPlugin, targetRelease);
                });

                final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
                while (System.nanoTime() < deadline
                        && mgmt.pendingChanges().changes().size() < 2) {
                    Thread.sleep(25);
                }
                assertEquals(1, confirmCount.get(), "Merged dependency confirmation must prompt exactly once");
                assertEquals(List.of("dev.turboism.plugin.recent-preview"), confirmedDeps);
                assertEquals(
                        List.of(depUrl, targetUrl),
                        requestedUrls.stream()
                                .filter(u -> u.equals(depUrl) || u.equals(targetUrl))
                                .toList(),
                        "Dependency must download before target");
                assertEquals(2, mgmt.pendingChanges().changes().size());
            } finally {
                window.close();
                if (dialogRef[0] != null) {
                    SwingUtilities.invokeAndWait(() -> dialogRef[0].dispose());
                }
            }
        }

        // --- Scenario B: Prerequisite download fails -> target must NOT be downloaded ---
        requestedUrls.clear();
        failDepDownload.set(true);
        final Path abortHome = home.resolve("abort");
        final PendingPluginOperations abortPending = new PendingPluginOperations(abortHome);
        try (var mgmt = new RuntimePluginManagementService(abortHome, Optional::empty, List::of);
                var market = new PluginMarketService(
                        abortHome,
                        client,
                        new PluginCatalogVerifier(),
                        new PluginCatalogStateStore(abortHome),
                        abortPending,
                        mgmt,
                        Optional::empty,
                        dev.turboism.core.FrameworkBuildInfo.current().apiVersion(),
                        ignored -> {})) {
            final var snap = market.snapshot(catalog).toCompletableFuture().get(5, TimeUnit.SECONDS);
            final var window = new PluginMarketWindow(en, market, mgmt, Locale.ENGLISH);
            window.setDependencyInstallConfirmer((target, plan) -> true);
            final JDialog[] dialogRef = new JDialog[1];
            try {
                SwingUtilities.invokeAndWait(() -> {
                    dialogRef[0] = (JDialog) invokeReturn(window, "createDialog");
                    final var model = get(window, "tableModel");
                    invoke(model, "setSnapshot", PluginMarketService.MarketSnapshot.class, snap);
                    set(window, "snapshot", snap);
                    invokeStartInstall(window, targetPlugin, targetRelease);
                });

                final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
                final boolean[] sawError = new boolean[1];
                while (System.nanoTime() < deadline) {
                    SwingUtilities.invokeAndWait(() -> {
                        final ActionFeedback feedback = (ActionFeedback) get(window, "actionFeedback");
                        sawError[0] = feedback.isErrorTone();
                    });
                    if (sawError[0]) {
                        break;
                    }
                    Thread.sleep(25);
                }
                assertTrue(sawError[0], "Prerequisite failure must report error feedback");
                assertFalse(
                        requestedUrls.contains(targetUrl),
                        "Target plugin must NOT be downloaded when prerequisite dependency fails");
                assertTrue(mgmt.pendingChanges().changes().isEmpty());
            } finally {
                window.close();
                if (dialogRef[0] != null) {
                    SwingUtilities.invokeAndWait(() -> dialogRef[0].dispose());
                }
            }
        }
    }

    @Test
    void loadedReadmeRemainsStableDuringActivePluginOperationWithoutUnavailableFlicker() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");
        final PluginCatalogClient remoteClient = new PluginCatalogClient(
                PluginCatalogClient.CATALOG_URI, PluginCatalogClient.SIGNATURE_URI, Duration.ofSeconds(5), uri -> {
                    if (uri.toString().contains("dev.turboism.stable")
                            && uri.toString().endsWith("/README.md")) {
                        return simpleHttpResponse(
                                uri, 200, "# Stable Remote README\n\nKeep reading while operation runs.");
                    }
                    throw new IOException("Offline");
                });
        final CatalogPlugin plugin = new CatalogPlugin(
                "dev.turboism.stable",
                "stable",
                "Stable Plugin",
                "Stable summary",
                "official",
                "Turboism",
                "MIT",
                "https://github.com/turboism/stable",
                "https://github.com/turboism/stable/issues",
                Map.of(),
                List.of(release("1.0.0")));
        final PluginCatalog catalog = new PluginCatalog(
                PluginCatalog.FORMAT, 2, 1L, Instant.now(), "0".repeat(64), "test-key", List.of(plugin));

        try (var mgmt = new RuntimePluginManagementService(home, Optional::empty, List::of);
                var market = new PluginMarketService(
                        home,
                        remoteClient,
                        new PluginCatalogVerifier(),
                        new PluginCatalogStateStore(home),
                        new PendingPluginOperations(home),
                        mgmt,
                        Optional::empty,
                        dev.turboism.core.FrameworkBuildInfo.current().apiVersion(),
                        ignored -> {})) {
            final var snap = market.snapshot(catalog).toCompletableFuture().get(5, TimeUnit.SECONDS);
            final var window = new PluginMarketWindow(localization(), market, mgmt, Locale.ENGLISH);
            final JDialog[] dialogRef = new JDialog[1];
            final CompletableFuture<OperationResult> inFlight = new CompletableFuture<>();
            try {
                SwingUtilities.invokeAndWait(() -> {
                    dialogRef[0] = (JDialog) invokeReturn(window, "createDialog");
                    final var model = get(window, "tableModel");
                    invoke(model, "setSnapshot", PluginMarketService.MarketSnapshot.class, snap);
                    set(window, "snapshot", snap);
                    invoke(window, "updateDetailPane", CatalogPlugin.class, plugin);
                });

                final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                final String[] readmeText = new String[1];
                while (System.nanoTime() < deadline) {
                    SwingUtilities.invokeAndWait(() -> {
                        final JEditorPane pane = (JEditorPane) get(window, "readmePane");
                        readmeText[0] = pane.getText();
                    });
                    if (readmeText[0] != null && readmeText[0].contains("Stable Remote README")) {
                        break;
                    }
                    Thread.sleep(25);
                }
                assertTrue(readmeText[0] != null && readmeText[0].contains("Stable Remote README"));

                SwingUtilities.invokeAndWait(() -> {
                    invokeRunOperation(window, plugin, () -> inFlight);
                    assertEquals(PluginMarketWindow.PluginOperationPhase.RUNNING, window.operationPhase(plugin.id()));
                    final JEditorPane pane = (JEditorPane) get(window, "readmePane");
                    assertTrue(pane.getText().contains("Stable Remote README"));
                    assertFalse(pane.getText().contains("market.readme.unavailable"));
                });

                inFlight.complete(OperationResult.accepted("OK", "ok"));
                SwingUtilities.invokeAndWait(() -> {
                    final JEditorPane pane = (JEditorPane) get(window, "readmePane");
                    assertTrue(pane.getText().contains("Stable Remote README"));
                    assertFalse(pane.getText().contains("market.readme.unavailable"));
                });
            } finally {
                inFlight.complete(OperationResult.accepted("OK", "ok"));
                window.close();
                if (dialogRef[0] != null) {
                    SwingUtilities.invokeAndWait(() -> dialogRef[0].dispose());
                }
            }
        }
    }

    @Test
    void rollbackPreflightPreventsReentrancyFailsClosedOnDependencyErrorAndProvidesRetryOnInstallFailure()
            throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");
        final List<PluginInfo> installed = List.of(new PluginInfo(
                "dev.turboism.multi",
                "Multi Plugin",
                "1.2.0",
                "",
                "ENABLED",
                "ENABLED",
                false,
                Optional.empty(),
                "workflow",
                List.of()));
        final PluginCatalogClient offlineClient = new PluginCatalogClient(
                PluginCatalogClient.CATALOG_URI, PluginCatalogClient.SIGNATURE_URI, Duration.ofSeconds(5), uri -> {
                    throw new IOException("Offline download");
                });
        final CatalogPlugin multi = new CatalogPlugin(
                "dev.turboism.multi",
                "multi",
                "Multi Plugin",
                "Multi summary",
                "official",
                "Turboism",
                "MIT",
                "https://github.com/turboism/multi",
                "https://github.com/turboism/multi/issues",
                Map.of(),
                List.of(release("1.2.0"), release("1.1.0")));
        final PluginCatalog catalog = new PluginCatalog(
                PluginCatalog.FORMAT, 2, 1L, Instant.now(), "0".repeat(64), "test-key", List.of(multi));

        try (var mgmt = new RuntimePluginManagementService(home, Optional::empty, () -> installed);
                var market = new PluginMarketService(
                        home,
                        offlineClient,
                        new PluginCatalogVerifier(),
                        new PluginCatalogStateStore(home),
                        new PendingPluginOperations(home),
                        mgmt,
                        Optional::empty,
                        dev.turboism.core.FrameworkBuildInfo.current().apiVersion(),
                        ignored -> {})) {
            final var snap = market.snapshot(catalog).toCompletableFuture().get(5, TimeUnit.SECONDS);
            final var window = new PluginMarketWindow(localization(), market, mgmt, Locale.ENGLISH);
            final AtomicInteger checkCalls = new AtomicInteger();
            final AtomicInteger confirmCalls = new AtomicInteger();
            final List<CompletableFuture<List<String>>> checkFutures =
                    List.of(new CompletableFuture<>(), new CompletableFuture<>(), new CompletableFuture<>());
            window.setRollbackDependentsChecker((pluginId, targetVersion) -> {
                final int idx = checkCalls.getAndIncrement();
                return idx < checkFutures.size() ? checkFutures.get(idx) : CompletableFuture.completedFuture(List.of());
            });
            window.setRollbackConfirmer((name, currentVer, targetVer, dependents) -> {
                confirmCalls.incrementAndGet();
                return true;
            });

            final JDialog[] dialogRef = new JDialog[1];
            try {
                SwingUtilities.invokeAndWait(() -> {
                    dialogRef[0] = (JDialog) invokeReturn(window, "createDialog");
                    final var model = get(window, "tableModel");
                    invoke(model, "setSnapshot", PluginMarketService.MarketSnapshot.class, snap);
                    set(window, "snapshot", snap);
                    invoke(window, "updateDetailPane", CatalogPlugin.class, multi);

                    final JComboBox<?> selector = findByName(dialogRef[0], "market.version.selector", JComboBox.class);
                    selector.setSelectedIndex(1); // 1.1.0 -> rollback

                    final JButton primary = findByName(dialogRef[0], "market.action.primary", JButton.class);
                    assertEquals("market.action.rollback", primary.getText());
                    assertTrue(primary.isEnabled());

                    // 1. Trigger rollback twice while dependency check is still in flight
                    primary.doClick();
                    primary.doClick();
                    assertEquals(1, checkCalls.get(), "Reentrant rollback clicks must only trigger one check");
                    assertEquals(
                            PluginMarketWindow.PluginOperationPhase.ROLLBACK_PREFLIGHT,
                            window.operationPhase("dev.turboism.multi"));

                    final JButton disabledPrimary = findByName(dialogRef[0], "market.action.primary", JButton.class);
                    final JComboBox<?> disabledSelector =
                            findByName(dialogRef[0], "market.version.selector", JComboBox.class);
                    assertFalse(disabledPrimary.isEnabled(), "Rollback button must be disabled during preflight");
                    assertFalse(disabledSelector.isEnabled(), "Version selector must be disabled during preflight");

                    final ActionFeedback feedback = (ActionFeedback) get(window, "actionFeedback");
                    assertTrue(feedback.statusText().contains("market.rollback.checking-dependents"));
                    assertTrue(feedback.progressBar().isVisible());
                });

                // 2. Fail dependency check -> must fail closed (no confirmation dialog) and offer Retry
                checkFutures.get(0).completeExceptionally(new IllegalStateException("metadata read error"));
                SwingUtilities.invokeAndWait(() -> {
                    assertEquals(0, confirmCalls.get(), "Failed dependency check must never prompt rollback confirm");
                    assertEquals(
                            PluginMarketWindow.PluginOperationPhase.IDLE, window.operationPhase("dev.turboism.multi"));
                    final ActionFeedback feedback = (ActionFeedback) get(window, "actionFeedback");
                    assertTrue(feedback.isErrorTone());
                    assertTrue(feedback.statusText().contains("market.rollback.check-failed"));
                    assertTrue(feedback.retryButton().isVisible()
                            && feedback.retryButton().isEnabled());

                    // Click retry on dependency check failure -> re-enters ROLLBACK_PREFLIGHT
                    feedback.retryButton().doClick();
                    assertEquals(2, checkCalls.get());
                    assertEquals(
                            PluginMarketWindow.PluginOperationPhase.ROLLBACK_PREFLIGHT,
                            window.operationPhase("dev.turboism.multi"));
                });

                // 3. Second check succeeds -> confirms -> download fails -> ActionFeedback offers Retry
                checkFutures.get(1).complete(List.of("Peer Plugin 1.0.0"));

                final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                final boolean[] retryReady = new boolean[1];
                while (System.nanoTime() < deadline) {
                    SwingUtilities.invokeAndWait(() -> {
                        final ActionFeedback feedback = (ActionFeedback) get(window, "actionFeedback");
                        retryReady[0] = feedback.isErrorTone()
                                && feedback.retryButton().isVisible()
                                && window.operationPhase("dev.turboism.multi")
                                        == PluginMarketWindow.PluginOperationPhase.IDLE;
                    });
                    if (retryReady[0]) {
                        break;
                    }
                    Thread.sleep(25);
                }
                assertTrue(retryReady[0], "Rollback install failure must expose clickable Retry button");

                SwingUtilities.invokeAndWait(() -> {
                    assertEquals(1, confirmCalls.get());
                    final ActionFeedback feedback = (ActionFeedback) get(window, "actionFeedback");
                    feedback.retryButton().doClick();
                    assertEquals(
                            3,
                            checkCalls.get(),
                            "Clicking Retry after rollback install failure must re-enter startRollback preflight");
                    assertEquals(
                            PluginMarketWindow.PluginOperationPhase.ROLLBACK_PREFLIGHT,
                            window.operationPhase("dev.turboism.multi"));
                });
            } finally {
                for (var future : checkFutures) {
                    future.complete(List.of());
                }
                window.close();
                if (dialogRef[0] != null) {
                    SwingUtilities.invokeAndWait(() -> dialogRef[0].dispose());
                }
            }
        }
    }

    private static void invokeStartInstall(
            final PluginMarketWindow window, final CatalogPlugin plugin, final CatalogRelease release) {
        try {
            final Method m = PluginMarketWindow.class.getDeclaredMethod(
                    "startInstallOrUpdate",
                    CatalogPlugin.class,
                    PluginMarketService.CatalogPluginLocalized.class,
                    CatalogRelease.class);
            m.setAccessible(true);
            m.invoke(
                    window,
                    plugin,
                    new PluginMarketService.CatalogPluginLocalized(plugin.name(), plugin.summary()),
                    release);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }

    private static HttpURLConnection binaryHttpResponse(final java.net.URI uri, final byte[] bytes) throws IOException {
        return new HttpURLConnection(uri.toURL()) {
            @Override
            public void disconnect() {}

            @Override
            public boolean usingProxy() {
                return false;
            }

            @Override
            public void connect() {}

            @Override
            public int getResponseCode() {
                return 200;
            }

            @Override
            public long getContentLengthLong() {
                return bytes.length;
            }

            @Override
            public InputStream getInputStream() {
                return new ByteArrayInputStream(bytes);
            }
        };
    }

    private static byte[] buildMinimalJar(
            final String id, final String version, final List<String> dependencyJsonObjects) throws IOException {
        final String deps = String.join(",", dependencyJsonObjects);
        final String descriptor = "{\"format\":\"turboism.plugin.meta\",\"schemaVersion\":3,\"id\":\"" + id
                + "\",\"name\":\"" + id + "\",\"version\":\"" + version + "\",\"description\":\"Test\","
                + "\"entrypoints\":[\"example.Plugin\"],\"turboismApi\":\"[0.67.0,1.0.0)\","
                + "\"authors\":[{\"name\":\"Test\"}],\"license\":\"MIT\",\"website\":\"https://example.test\",\"resources\":[],"
                + "\"i18n\":{\"baseName\":\"META-INF/turboism/i18n/messages\",\"locales\":[]},"
                + "\"dependencies\":[" + deps + "],\"permissions\":[],\"capabilities\":[],"
                + "\"environment\":{\"requiresCubism\":false,\"ui\":\"none\"},"
                + "\"category\":\"development\",\"tags\":[\"test\"]}";
        final var out = new java.io.ByteArrayOutputStream();
        try (var jar = new java.util.jar.JarOutputStream(out)) {
            jar.putNextEntry(new java.util.zip.ZipEntry("META-INF/turboism/plugin.json"));
            jar.write(descriptor.getBytes(StandardCharsets.UTF_8));
            jar.closeEntry();
            jar.putNextEntry(new java.util.zip.ZipEntry("META-INF/turboism/i18n/messages.properties"));
            jar.write("plugin.name=Test\nplugin.description=Test\n".getBytes(StandardCharsets.UTF_8));
            jar.closeEntry();
            jar.putNextEntry(new java.util.zip.ZipEntry("example/Plugin.class"));
            jar.write(new byte[] {0});
            jar.closeEntry();
        }
        return out.toByteArray();
    }

    private static <T extends Component> T findByName(final Container root, final String name, final Class<T> type) {
        for (Component c : root.getComponents()) {
            if (name.equals(c.getName()) && type.isInstance(c)) {
                return type.cast(c);
            }
            if (c instanceof Container child) {
                final T found = findByName(child, name, type);
                if (found != null) return found;
            }
        }
        return null;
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

    @Test
    void wrapFlowLayoutMatchesFlowLayoutBreaksAndSubtractsIntermediateAncestorInsets() {
        final javax.swing.JPanel outer = new javax.swing.JPanel(new java.awt.BorderLayout());
        outer.setSize(450, 300);
        final javax.swing.JPanel paddedMiddle = new javax.swing.JPanel();
        paddedMiddle.setLayout(new javax.swing.BoxLayout(paddedMiddle, javax.swing.BoxLayout.Y_AXIS));
        paddedMiddle.setBorder(javax.swing.BorderFactory.createEmptyBorder(0, 14, 0, 14));
        final javax.swing.JPanel wrapRow =
                new javax.swing.JPanel(new dev.turboism.ui.panel.WrapFlowLayout(java.awt.FlowLayout.LEFT, 6, 4));
        // Available width inside paddedMiddle = 450 - 28 = 422; maxWidth = 422 - 12 = 410.
        // Two 205px items satisfy x + d.width = 410 <= maxWidth, so FlowLayout keeps them on one row.
        final javax.swing.JPanel first = new javax.swing.JPanel();
        first.setPreferredSize(new java.awt.Dimension(205, 24));
        final javax.swing.JPanel second = new javax.swing.JPanel();
        second.setPreferredSize(new java.awt.Dimension(205, 24));
        wrapRow.add(first);
        wrapRow.add(second);
        paddedMiddle.add(wrapRow);
        outer.add(paddedMiddle, java.awt.BorderLayout.NORTH);

        final java.awt.Dimension oneRowPref = wrapRow.getPreferredSize();
        assertEquals(
                24 + 8, oneRowPref.height, "Items fitting FlowLayout single row must not reserve a phantom blank row");

        // Adding a 30px item pushes x + d.width = 446 > 410 inside paddedMiddle even before paddedMiddle is laid out.
        final javax.swing.JPanel third = new javax.swing.JPanel();
        third.setPreferredSize(new java.awt.Dimension(30, 24));
        wrapRow.add(third);
        final java.awt.Dimension twoRowPref = wrapRow.getPreferredSize();
        assertEquals(
                24 + 4 + 24 + 8, twoRowPref.height, "Intermediate ancestor insets must be subtracted before wrapping");
    }

    @Test
    void changelogTabLoadsLazilyRefreshesOnVersionSwitchDiscardsStaleResponsesAndShowsReleaseLinkFallback()
            throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");
        final CountDownLatch slowPluginRequested = new CountDownLatch(1);
        final CountDownLatch releaseSlowPlugin = new CountDownLatch(1);
        final AtomicInteger changelogFetches = new AtomicInteger();

        final PluginCatalogClient remoteClient = new PluginCatalogClient(
                PluginCatalogClient.CATALOG_URI, PluginCatalogClient.SIGNATURE_URI, Duration.ofSeconds(5), uri -> {
                    final String path = uri.getPath();
                    if (path.contains("/changelogs/")) {
                        changelogFetches.incrementAndGet();
                    }
                    if (path.endsWith("/changelogs/dev.turboism.alpha/2.0.0/CHANGELOG.md")) {
                        return mockHttp(uri, 200, "## Alpha 2.0.0\n\n- Shiny v2 features.");
                    }
                    if (path.endsWith("/changelogs/dev.turboism.alpha/1.0.0/CHANGELOG.md")) {
                        return mockHttp(uri, 200, "## Alpha 1.0.0\n\n- Initial release.");
                    }
                    if (path.endsWith("/changelogs/dev.turboism.slow/1.0.0/CHANGELOG.md")) {
                        slowPluginRequested.countDown();
                        try {
                            releaseSlowPlugin.await(5, TimeUnit.SECONDS);
                        } catch (InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                        }
                        return mockHttp(uri, 200, "## STALE SLOW CHANGELOG");
                    }
                    if (path.endsWith("/changelogs/dev.turboism.fast/1.0.0/CHANGELOG.md")) {
                        return mockHttp(uri, 200, "## Fast Plugin 1.0.0\n\n- Arrived second.");
                    }
                    return mockHttp(uri, 404, "");
                });

        final CatalogRelease alphaV2 = sampleRelease("2.0.0", "https://github.com/turboism/alpha/releases/tag/v2.0.0");
        final CatalogRelease alphaV1 = sampleRelease("1.0.0", "https://github.com/turboism/alpha/releases/tag/v1.0.0");
        final CatalogPlugin alpha = samplePlugin("dev.turboism.alpha", "Alpha", List.of(alphaV2, alphaV1));
        final CatalogPlugin slow = samplePlugin(
                "dev.turboism.slow",
                "Slow",
                List.of(sampleRelease("1.0.0", "https://github.com/turboism/slow/releases/tag/v1.0.0")));
        final CatalogPlugin fast = samplePlugin(
                "dev.turboism.fast",
                "Fast",
                List.of(sampleRelease("1.0.0", "https://github.com/turboism/fast/releases/tag/v1.0.0")));
        final CatalogPlugin missing = samplePlugin(
                "dev.turboism.missing",
                "Missing",
                List.of(sampleRelease("1.0.0", "https://github.com/turboism/missing/releases/tag/v1.0.0")));

        final PluginCatalog catalog = new PluginCatalog(
                PluginCatalog.FORMAT,
                2,
                12,
                Instant.now(),
                "0".repeat(64),
                "test-key",
                List.of(alpha, slow, fast, missing));
        final List<PluginInfo> installed = List.of(new PluginInfo(
                "dev.turboism.alpha",
                "Alpha",
                "1.0.0",
                "",
                "ENABLED",
                "ENABLED",
                false,
                Optional.empty(),
                "workflow",
                List.of()));

        try (var mgmt = new RuntimePluginManagementService(home, Optional::empty, () -> installed);
                var market = new PluginMarketService(
                        home,
                        remoteClient,
                        new PluginCatalogVerifier(),
                        new PluginCatalogStateStore(home),
                        new PendingPluginOperations(home),
                        mgmt,
                        Optional::empty,
                        dev.turboism.core.FrameworkBuildInfo.current().apiVersion(),
                        ignored -> {})) {
            final var snap = market.snapshot(catalog).toCompletableFuture().get(5, TimeUnit.SECONDS);
            final var window = new PluginMarketWindow(localization(), market, mgmt, Locale.ENGLISH);
            final JDialog[] dialogRef = new JDialog[1];
            try {
                SwingUtilities.invokeAndWait(() -> {
                    dialogRef[0] = (JDialog) invokeReturn(window, "createDialog");
                    final var model = get(window, "tableModel");
                    invoke(model, "setSnapshot", PluginMarketService.MarketSnapshot.class, snap);
                    set(window, "snapshot", snap);
                    invoke(window, "updateDetailPane", CatalogPlugin.class, alpha);
                });

                // README tab is initially selected; changelog should NOT be fetched lazily until tab is opened.
                assertEquals(0, changelogFetches.get(), "Changelog must not be fetched before tab is selected");

                // Switch to Changelog tab -> loads v2.0.0 changelog.
                SwingUtilities.invokeAndWait(() -> {
                    final javax.swing.JTabbedPane tabs =
                            findByName(dialogRef[0], "market.detail.tabs", javax.swing.JTabbedPane.class);
                    tabs.setSelectedIndex(1);
                });
                awaitEditorContains(window, "changelogPane", "Alpha 2.0.0");

                // Switch version selector to v1.0.0 -> refreshes changelog for v1.0.0 while keeping Changelog tab open.
                SwingUtilities.invokeAndWait(() -> {
                    final JComboBox<?> selector = findByName(dialogRef[0], "market.version.selector", JComboBox.class);
                    selector.setSelectedIndex(1);
                });
                awaitEditorContains(window, "changelogPane", "Alpha 1.0.0");

                // Rapid switch: start slow plugin changelog, then switch to fast plugin before slow finishes.
                SwingUtilities.invokeAndWait(() -> {
                    invoke(window, "updateDetailPane", CatalogPlugin.class, slow);
                    final javax.swing.JTabbedPane tabs =
                            findByName(dialogRef[0], "market.detail.tabs", javax.swing.JTabbedPane.class);
                    tabs.setSelectedIndex(1);
                });
                assertTrue(slowPluginRequested.await(5, TimeUnit.SECONDS));

                SwingUtilities.invokeAndWait(() -> {
                    invoke(window, "updateDetailPane", CatalogPlugin.class, fast);
                    final javax.swing.JTabbedPane tabs =
                            findByName(dialogRef[0], "market.detail.tabs", javax.swing.JTabbedPane.class);
                    tabs.setSelectedIndex(1);
                });
                awaitEditorContains(window, "changelogPane", "Fast Plugin 1.0.0");

                // Release slow plugin response and verify it does NOT overwrite fast plugin's changelog.
                releaseSlowPlugin.countDown();
                Thread.sleep(150);
                final String[] afterStale = new String[1];
                SwingUtilities.invokeAndWait(() -> {
                    final JEditorPane pane = (JEditorPane) get(window, "changelogPane");
                    afterStale[0] = pane.getText();
                });
                assertTrue(afterStale[0].contains("Fast Plugin 1.0.0"), afterStale[0]);
                assertFalse(afterStale[0].contains("STALE SLOW CHANGELOG"), afterStale[0]);

                // Missing changelog falls back to localized message + open-release button.
                SwingUtilities.invokeAndWait(() -> {
                    invoke(window, "updateDetailPane", CatalogPlugin.class, missing);
                    final javax.swing.JTabbedPane tabs =
                            findByName(dialogRef[0], "market.detail.tabs", javax.swing.JTabbedPane.class);
                    tabs.setSelectedIndex(1);
                });
                awaitEditorContains(window, "changelogPane", "market.changelog.unavailable");
                SwingUtilities.invokeAndWait(() -> {
                    final JButton openRelease = findByName(dialogRef[0], "market.action.open-release", JButton.class);
                    assertTrue(openRelease.isVisible());
                });
            } finally {
                releaseSlowPlugin.countDown();
                window.close();
                if (dialogRef[0] != null) {
                    SwingUtilities.invokeAndWait(() -> dialogRef[0].dispose());
                }
            }
        }
    }

    @Test
    void startUpdateAllShowsBulkPreviewDialogFiltersUncheckedPluginsAndAbortsOnCancel() throws Exception {
        final CatalogPlugin p1 = samplePlugin(
                "dev.turboism.u1",
                "Plugin One",
                List.of(sampleRelease("2.0.0", "https://github.com/turboism/u1/releases/tag/v2.0.0")));
        final CatalogPlugin p2 = samplePlugin(
                "dev.turboism.u2",
                "Plugin Two",
                List.of(sampleRelease("2.0.0", "https://github.com/turboism/u2/releases/tag/v2.0.0")));
        final List<PluginInfo> installed = List.of(
                new PluginInfo(
                        "dev.turboism.u1",
                        "Plugin One",
                        "1.0.0",
                        "",
                        "ENABLED",
                        "ENABLED",
                        false,
                        Optional.empty(),
                        "workflow",
                        List.of()),
                new PluginInfo(
                        "dev.turboism.u2",
                        "Plugin Two",
                        "1.0.0",
                        "",
                        "ENABLED",
                        "ENABLED",
                        false,
                        Optional.empty(),
                        "workflow",
                        List.of()));
        final PluginCatalog catalog = new PluginCatalog(
                PluginCatalog.FORMAT, 2, 12, Instant.now(), "0".repeat(64), "test-key", List.of(p1, p2));

        try (var mgmt = new RuntimePluginManagementService(home, Optional::empty, () -> installed)) {
            final PluginMarketService market = mgmt.marketService();
            final var snap = market.snapshot(catalog).toCompletableFuture().get(5, TimeUnit.SECONDS);
            final var window = new PluginMarketWindow(localization(), market, mgmt, Locale.ENGLISH);
            final List<BulkUpdatePreviewDialog.UpdateItem> seenItems = new ArrayList<>();
            final List<String> enqueued = new ArrayList<>();
            SwingUtilities.invokeAndWait(() -> {
                set(window, "snapshot", snap);
                // 1. Cancel preview -> no operations enqueued.
                window.setBulkUpdatePreviewConfirmer(items -> {
                    seenItems.addAll(items);
                    return Optional.empty();
                });
                window.startUpdateAll();
                assertEquals(2, seenItems.size());
                assertEquals("1.0.0", seenItems.get(0).installedVersion());
                assertEquals(PluginMarketWindow.PluginOperationPhase.IDLE, window.operationPhase("dev.turboism.u1"));
                assertEquals(PluginMarketWindow.PluginOperationPhase.IDLE, window.operationPhase("dev.turboism.u2"));

                // 2. Uncheck p2 -> only p1 enters download/operation queue.
                window.setBulkUpdatePreviewConfirmer(items -> Optional.of(List.of(items.get(0))));
                window.startUpdateAll();
                if (window.operationPhase("dev.turboism.u1") != PluginMarketWindow.PluginOperationPhase.IDLE) {
                    enqueued.add("dev.turboism.u1");
                }
                if (window.operationPhase("dev.turboism.u2") != PluginMarketWindow.PluginOperationPhase.IDLE) {
                    enqueued.add("dev.turboism.u2");
                }
            });
            window.close();
            market.close();
            awaitMarketExecutorsTerminated(market);
            assertEquals(List.of("dev.turboism.u1"), enqueued);
        }
    }

    private static final long EXECUTOR_TERMINATION_TIMEOUT_SECONDS = 10L;

    private static void awaitMarketExecutorsTerminated(final PluginMarketService market) throws Exception {
        for (final String fieldName : List.of("marketExecutor", "readExecutor", "metricsExecutor")) {
            final Field field = PluginMarketService.class.getDeclaredField(fieldName);
            field.setAccessible(true);
            final java.util.concurrent.ExecutorService executor =
                    (java.util.concurrent.ExecutorService) field.get(market);
            executor.shutdownNow();
            executor.awaitTermination(EXECUTOR_TERMINATION_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        }
    }

    private static void awaitEditorContains(
            final PluginMarketWindow window, final String fieldName, final String expected) throws Exception {
        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        final String[] text = new String[1];
        while (System.nanoTime() < deadline) {
            SwingUtilities.invokeAndWait(() -> {
                final JEditorPane pane = (JEditorPane) get(window, fieldName);
                text[0] = pane.getText();
            });
            if (text[0] != null && text[0].contains(expected)) {
                return;
            }
            Thread.sleep(25);
        }
        assertTrue(
                text[0] != null && text[0].contains(expected),
                "Expected " + fieldName + " to contain '" + expected + "', got: " + text[0]);
    }

    private static CatalogRelease sampleRelease(final String version, final String releaseUrl) {
        final CatalogArtifact artifact = new CatalogArtifact(
                "application/java-archive",
                "plugin-" + version + ".jar",
                "https://github.com/turboism/sample/releases/download/v" + version + "/plugin.jar",
                "0".repeat(64),
                "1".repeat(64),
                1024L);
        return new CatalogRelease(
                version,
                "stable",
                "active",
                Instant.now(),
                "workflow",
                List.of("sample"),
                "[0.67.0,2.0.0)",
                false,
                List.of(),
                List.of("windows-x64", "linux-x64", "macos-arm64"),
                List.of(),
                List.of(),
                releaseUrl,
                Optional.empty(),
                artifact,
                true);
    }

    private static CatalogPlugin samplePlugin(final String id, final String name, final List<CatalogRelease> releases) {
        return new CatalogPlugin(
                id,
                id.substring(id.lastIndexOf('.') + 1),
                name,
                "Summary for " + name,
                "community",
                "Author",
                "MIT",
                "https://github.com/turboism/" + id,
                "https://github.com/turboism/" + id + "/issues",
                Map.of(),
                releases);
    }

    private static HttpURLConnection mockHttp(final java.net.URI uri, final int status, final String body)
            throws IOException {
        final byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        return new HttpURLConnection(uri.toURL()) {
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
            public InputStream getInputStream() {
                return new ByteArrayInputStream(bytes);
            }

            @Override
            public InputStream getErrorStream() {
                return new ByteArrayInputStream(bytes);
            }
        };
    }

    private static Object invokeReturn(final Object target, final String name) {
        try {
            final Method method = target.getClass().getDeclaredMethod(name);
            method.setAccessible(true);
            return method.invoke(target);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }

    private static PluginLocalization localization() {
        return FakePluginContext.passThroughLocalization(Locale.ENGLISH);
    }

    private static void set(Object target, String name, Object value) {
        try {
            final Field field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            field.set(target, value);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }

    private static void invoke(Object target, String name) {
        invoke(target, name, null, null);
    }

    private static void invoke(Object target, String name, Class<?> type, Object value) {
        try {
            final Method method = type == null
                    ? target.getClass().getDeclaredMethod(name)
                    : target.getClass().getDeclaredMethod(name, type);
            method.setAccessible(true);
            if (type == null) method.invoke(target);
            else method.invoke(target, value);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }
}
