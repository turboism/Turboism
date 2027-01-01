package dev.turboism.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.pluginmanagement.PluginCatalog;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogArtifact;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogPlugin;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogRelease;
import dev.turboism.pluginmanagement.PluginMarketService;
import dev.turboism.pluginmanagement.RuntimePluginManagementService;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.runtime.RuntimeLogReader;
import dev.turboism.shell.management.PluginManagementWindows;
import dev.turboism.shell.market.PluginMarketWindow;
import dev.turboism.shell.shared.ActionFeedback;
import dev.turboism.shell.shared.PluginReadmeRenderer;
import dev.turboism.shell.shared.ShellThemeTokens;
import dev.turboism.shell.shared.ShellWindowHost;
import dev.turboism.shell.shared.TableEmptyState;
import dev.turboism.test.plugin.FakePluginContext;
import java.awt.Color;
import java.awt.GraphicsEnvironment;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.SocketTimeoutException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.JDialog;
import javax.swing.JEditorPane;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ShellRedesignComponentsTest {

    @TempDir
    Path home;

    @Test
    void shellThemeTokensDetectLuminanceAndResolveDistinctDarkAndLightPalettes() {
        assertTrue(ShellThemeTokens.isDark(new Color(0x121316)));
        assertTrue(ShellThemeTokens.isDark(new Color(0x202124)));
        assertFalse(ShellThemeTokens.isDark(Color.WHITE));
        assertFalse(ShellThemeTokens.isDark(new Color(0xF3F4F6)));
        assertFalse(ShellThemeTokens.isDark((Color) null));

        assertNotEquals(ShellThemeTokens.officialBadge(true), ShellThemeTokens.officialBadge(false));
        assertNotEquals(ShellThemeTokens.thirdPartyBadge(true), ShellThemeTokens.thirdPartyBadge(false));
        assertNotEquals(
                ShellThemeTokens.hotReloadSupportedBadge(true), ShellThemeTokens.hotReloadSupportedBadge(false));
        assertNotEquals(ShellThemeTokens.hotReloadRestartBadge(true), ShellThemeTokens.hotReloadRestartBadge(false));
        assertNotEquals(ShellThemeTokens.linkForeground(true), ShellThemeTokens.linkForeground(false));
        assertNotEquals(ShellThemeTokens.errorForeground(true), ShellThemeTokens.errorForeground(false));

        final String darkHtml = PluginReadmeRenderer.render(
                "# Title\n\n[Link](https://example.test)", Color.WHITE, new Color(0x1F1F23));
        assertTrue(darkHtml.contains(ShellThemeTokens.linkHex(true)));
        assertTrue(darkHtml.contains(ShellThemeTokens.codeBlockBackgroundHex(true)));
    }

    @Test
    void tableEmptyStateSwitchesBetweenContentEmptyAndErrorWithActionCallback() throws Exception {
        final AtomicBoolean actionInvoked = new AtomicBoolean();
        SwingUtilities.invokeAndWait(() -> {
            final TableEmptyState state = new TableEmptyState(new JScrollPane(new JTable()));
            assertFalse(state.isShowingEmpty());
            assertFalse(state.actionButton().isVisible());

            state.showEmpty("No matches", "Clear filters", () -> actionInvoked.set(true));
            assertTrue(state.isShowingEmpty());
            assertFalse(state.isShowingError());
            assertEquals("No matches", state.currentMessage());
            assertTrue(state.actionButton().isVisible());
            assertEquals("Clear filters", state.actionButton().getText());
            state.actionButton().doClick();
            assertTrue(actionInvoked.get());

            state.showError("Load failed", "Connection timed out", "Retry", () -> actionInvoked.set(false));
            assertTrue(state.isShowingEmpty());
            assertTrue(state.isShowingError());
            assertEquals("Retry", state.actionButton().getText());
            state.actionButton().doClick();
            assertFalse(actionInvoked.get());

            state.showContent();
            assertFalse(state.isShowingEmpty());
            assertFalse(state.actionButton().isVisible());
        });
    }

    @Test
    void actionFeedbackDrivesProgressCancelAndFormattedUpdateFailures() throws Exception {
        final PluginLocalization i18n = FakePluginContext.passThroughLocalization(Locale.ENGLISH);
        final AtomicBoolean cancelled = new AtomicBoolean();
        final AtomicBoolean retried = new AtomicBoolean();
        SwingUtilities.invokeAndWait(() -> {
            final ActionFeedback feedback = new ActionFeedback(i18n);
            feedback.showBusy("Loading…", () -> cancelled.set(true));
            assertTrue(feedback.progressBar().isVisible());
            assertTrue(feedback.progressBar().isIndeterminate());
            assertTrue(feedback.cancelButton().isVisible());
            assertFalse(feedback.retryButton().isVisible());
            feedback.cancelButton().doClick();
            assertTrue(cancelled.get());

            feedback.showProgress("Downloading…", 42, () -> {});
            assertFalse(feedback.progressBar().isIndeterminate());
            assertEquals(42, feedback.progressBar().getValue());

            feedback.showFailure(
                    "market.status.error", new SocketTimeoutException("read timed out"), () -> retried.set(true));
            assertFalse(feedback.progressBar().isVisible());
            assertFalse(feedback.cancelButton().isVisible());
            assertTrue(feedback.retryButton().isVisible());
            assertTrue(feedback.statusText().contains("updates.error.timeout"));
            feedback.retryButton().doClick();
            assertTrue(retried.get());

            feedback.showSuccess("Done");
            assertFalse(feedback.progressBar().isVisible());
            assertFalse(feedback.retryButton().isVisible());
            assertEquals("Done", feedback.statusText());
        });
    }

    @Test
    void pluginMarketUsesSourceHeaderLocalizedCategoriesHyperlinkListenerAndEmptyState() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");
        final PluginLocalization i18n = new PluginLocalization() {
            @Override
            public Locale locale() {
                return Locale.ENGLISH;
            }

            @Override
            public String text(final String key) {
                return switch (key) {
                    case "market.column.source" -> "Source";
                    case "plugin.category.workflow" -> "Workflow";
                    case "market.state.all" -> "All";
                    case "market.status.empty" -> "No plugins found matching current filter.";
                    case "common.clear-filters" -> "Clear filters";
                    default -> key;
                };
            }

            @Override
            public String format(final String key, final Object... arguments) {
                return key;
            }

            @Override
            public boolean contains(final String key) {
                return true;
            }
        };

        try (var mgmt = new RuntimePluginManagementService(home, Optional::empty, List::of)) {
            final PluginMarketService marketService = mgmt.marketService();
            final CatalogPlugin plugin = new CatalogPlugin(
                    "dev.turboism.workflow.sample",
                    "sample-workflow",
                    "Sample Workflow",
                    "Workflow automation helper",
                    "official",
                    "CoreTeam",
                    "MIT",
                    "https://turboism.dev/plugins/sample-workflow",
                    "https://turboism.dev/issues",
                    Map.of(),
                    List.of(new CatalogRelease(
                            "1.0.0",
                            "stable",
                            "active",
                            Instant.now(),
                            "workflow",
                            List.of("automation"),
                            "[0.67.0,1.0.0)",
                            false,
                            List.of(),
                            List.of("linux-x64"),
                            List.of(),
                            List.of(),
                            "https://turboism.dev/plugins/sample-workflow",
                            Optional.empty(),
                            new CatalogArtifact(
                                    "application/java-archive",
                                    "sample.jar",
                                    "https://turboism.dev/sample.jar",
                                    "0".repeat(64),
                                    "0".repeat(64),
                                    128L),
                            true)));
            final PluginCatalog catalog = new PluginCatalog(
                    PluginCatalog.FORMAT, 2, 1L, Instant.now(), "0".repeat(64), "key", List.of(plugin));
            final var snapshot =
                    marketService.snapshot(catalog).toCompletableFuture().get(5, TimeUnit.SECONDS);

            final PluginMarketWindow window = new PluginMarketWindow(i18n, marketService, mgmt, Locale.ENGLISH);
            SwingUtilities.invokeAndWait(() -> {
                final JDialog dialog = (JDialog) invoke(window, "createDialog");
                assertNotNull(dialog);
                try {
                    final PluginMarketWindow.MarketTableModel model =
                            (PluginMarketWindow.MarketTableModel) get(window, "tableModel");
                    final JTable table = (JTable) get(window, "table");
                    final JEditorPane readmePane = (JEditorPane) get(window, "readmePane");
                    final TableEmptyState emptyState = (TableEmptyState) get(window, "tableEmptyState");

                    assertEquals("Source", model.getColumnName(5));
                    assertEquals(130, table.getColumnModel().getColumn(6).getPreferredWidth());
                    assertTrue(
                            readmePane.getHyperlinkListeners().length > 0,
                            "readmePane must register a HyperlinkListener");

                    model.setSnapshot(snapshot);
                    invoke(window, "populateFilterDropdowns", PluginCatalog.class, catalog);
                    invoke(window, "applyFilters");

                    assertEquals("Workflow", model.getValueAt(0, 3));
                    assertFalse(emptyState.isShowingEmpty());

                    window.setStatusFilter(PluginMarketWindow.StatusFilter.INSTALLED);
                    assertEquals(0, table.getRowCount());
                    assertTrue(emptyState.isShowingEmpty());
                    assertEquals("No plugins found matching current filter.", emptyState.currentMessage());
                    assertTrue(emptyState.actionButton().isVisible());

                    emptyState.actionButton().doClick();
                    assertEquals(1, table.getRowCount());
                    assertFalse(emptyState.isShowingEmpty());
                } finally {
                    dialog.dispose();
                }
            });
        }
    }

    @Test
    void coreLogWindowAndPluginManagerShowTableEmptyStateWhenEmpty() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");
        final PluginLocalization i18n = FakePluginContext.passThroughLocalization(Locale.ENGLISH);

        final CoreLogWindow logWindow = new CoreLogWindow(i18n, RuntimeLogReader.unavailable());
        try {
            SwingUtilities.invokeAndWait(() -> {
                final JDialog dialog = (JDialog) invoke(logWindow, "createDialog");
                try {
                    invoke(logWindow, "refresh", boolean.class, true);
                    final TableEmptyState logEmptyState = (TableEmptyState) get(logWindow, "logEmptyState");
                    assertTrue(logEmptyState.isShowingEmpty());
                    assertEquals("logs.empty", logEmptyState.currentMessage());
                } finally {
                    dialog.dispose();
                }
            });
        } finally {
            logWindow.close();
        }

        try (ShellWindowHost host = new ShellWindowHost()) {
            final CorePluginManagement emptyMgmt = new CorePluginManagement() {
                @Override
                public List<PluginInfo> plugins() {
                    return List.of();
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
            final PluginManagementWindows pmw = new PluginManagementWindows(host, i18n, List::of, emptyMgmt);
            SwingUtilities.invokeAndWait(() -> {
                final JDialog dialog = pmw.createPluginsDialog();
                try {
                    invoke(pmw, "updatePluginTableEmptyState");
                    final TableEmptyState emptyState = (TableEmptyState) get(pmw, "pluginTableEmptyState");
                    assertTrue(emptyState.isShowingEmpty());
                    assertEquals("plugins.empty", emptyState.currentMessage());
                } finally {
                    dialog.dispose();
                }
            });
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
}
