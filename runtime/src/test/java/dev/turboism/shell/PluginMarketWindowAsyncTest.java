package dev.turboism.shell;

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
                dev.turboism.kernel.PythonInterpreterPreflight.CODE_RUNTIME_UNAVAILABLE,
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
