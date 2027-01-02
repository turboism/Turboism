package dev.turboism.shell.management;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.sdk.i18n.PluginLocalization;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import javax.swing.RowFilter;
import javax.swing.table.TableRowSorter;
import org.junit.jupiter.api.Test;

/** Core Plugins table exposes localized Category/Tags and the existing row filter matches them. */
class PluginTableModelTest {

    private static final PluginLocalization I18N = new PluginLocalization() {
        @Override
        public Locale locale() {
            return Locale.ENGLISH;
        }

        @Override
        public String text(final String key) {
            return switch (key) {
                case "plugins.column.enabled" -> "Enabled";
                case "plugins.column.name" -> "Name";
                case "plugins.column.version" -> "Version";
                case "plugins.column.status" -> "Status";
                case "plugins.column.author" -> "Author";
                case "plugins.column.startup-time" -> "Startup";
                case "plugins.startup-time.ms" -> "{0} ms";
                case "plugins.column.category" -> "Category";
                case "plugins.status.after-restart" -> "After restart: {0}";
                case "plugin.category.modeling" -> "Modeling";
                case "plugin.category.workflow" -> "Workflow";
                case "plugin.category.system" -> "System";
                case "plugin.category.other" -> "Other";
                case "plugins.core" -> "Core";
                case "plugins.column.runtime" -> "Runtime";
                case "plugins.runtime.java" -> "Java";
                case "plugins.runtime.python" -> "Python";
                case "plugins.state.enabled" -> "Enabled";
                case "plugins.state.disabled" -> "Disabled";
                case "plugins.state.not-installed" -> "Not installed";
                case "plugins.state.dependency-failed" -> "Dependency failed";
                case "plugins.state.worker-crashed" -> "Worker crashed";
                case "plugins.state.dependency-crashed" -> "Dependency crashed";
                case "plugins.pending.install" -> "Pending install";
                case "plugins.pending.uninstall" -> "Pending uninstall";
                case "plugins.pending.update" -> "Pending update ({0})";
                default -> "?" + key;
            };
        }

        @Override
        public String format(final String key, final Object... arguments) {
            final String template = text(key);
            if (arguments != null && arguments.length > 0 && template.contains("{0}")) {
                return template.replace("{0}", String.valueOf(arguments[0]));
            }
            return template;
        }

        @Override
        public boolean contains(final String key) {
            return true;
        }
    };

    private static CorePluginManagement.PluginInfo row(
            final String id, final String name, final String category, final List<String> tags, final boolean core) {
        return new CorePluginManagement.PluginInfo(
                id,
                name,
                "1.0.0",
                "",
                "ENABLED",
                "ENABLED",
                core,
                Optional.empty(),
                category,
                tags,
                List.of(
                        new CorePluginManagement.Author("First Author", Optional.empty()),
                        new CorePluginManagement.Author("Second Author", Optional.of("second@example.test"))));
    }

    @Test
    void installedCountExcludesCoreAndIgnoresFiltering() {
        final PluginManagementWindows.PluginTableModel model = new PluginManagementWindows.PluginTableModel(I18N);
        assertEquals(0, model.installedPluginCount());
        model.setPlugins(List.of(
                row("core", "Core", "system", List.of(), true),
                row("a.plugin", "Plugin A", "modeling", List.of(), false),
                row("b.plugin", "Plugin B", "workflow", List.of(), false)));
        final TableRowSorter<PluginManagementWindows.PluginTableModel> sorter = new TableRowSorter<>(model);
        sorter.setRowFilter(RowFilter.regexFilter("Plugin A", PluginManagementWindows.PluginTableModel.COLUMN_NAME));
        assertEquals(1, sorter.getViewRowCount());
        assertEquals(2, model.installedPluginCount());

        model.setPlugins(List.of(row("core", "Core", "system", List.of(), true)));
        assertEquals(0, model.installedPluginCount());
    }

    @Test
    void tableShowsEightColumnsIncludingInlineEnabledCheckbox() {
        final PluginManagementWindows.PluginTableModel model = new PluginManagementWindows.PluginTableModel(I18N);
        model.setPlugins(List.of(row("a.plugin", "Localized A", "modeling", List.of("parameter"), false)));

        assertEquals(8, model.getColumnCount());
        assertEquals("Enabled", model.getColumnName(0));
        assertEquals("Name", model.getColumnName(1));
        assertEquals("Version", model.getColumnName(2));
        assertEquals("Status", model.getColumnName(3));
        assertEquals("Category", model.getColumnName(4));
        assertEquals("Runtime", model.getColumnName(5));
        assertEquals("Author", model.getColumnName(6));
        assertEquals("Startup", model.getColumnName(7));
        assertEquals(Boolean.class, model.getColumnClass(0));
        assertEquals(Boolean.TRUE, model.getValueAt(0, 0));
        assertEquals("Localized A", model.getValueAt(0, 1));
        assertEquals("1.0.0", model.getValueAt(0, 2));
        assertEquals("Enabled", model.getValueAt(0, 3));
        assertEquals("Modeling", model.getValueAt(0, 4));
        assertEquals("Java", model.getValueAt(0, 5));
        assertEquals("First Author, Second Author", model.getValueAt(0, 6));
        assertEquals("-", model.getValueAt(0, 7));
    }

    @Test
    void startupTimeColumnFormatsMillisecondsAndSortsNumericallyWithMissingRowsLast() {
        final PluginManagementWindows.PluginTableModel model = new PluginManagementWindows.PluginTableModel(I18N);
        model.setPlugins(List.of(
                new CorePluginManagement.PluginInfo(
                        "core", "Core", "1.0.0", "", "ENABLED", "ENABLED", true, Optional.empty(), "system", List.of()),
                new CorePluginManagement.PluginInfo(
                        "fast.plugin",
                        "Fast",
                        "1.0.0",
                        "",
                        "ENABLED",
                        "ENABLED",
                        false,
                        Optional.empty(),
                        "modeling",
                        List.of(),
                        List.of(),
                        Optional.of(new CorePluginManagement.StartupMetrics(0L, 0L, 0L, "queue=0 commit=0"))),
                new CorePluginManagement.PluginInfo(
                        "slow.plugin",
                        "Slow",
                        "1.0.0",
                        "",
                        "ENABLED",
                        "ENABLED",
                        false,
                        Optional.empty(),
                        "modeling",
                        List.of(),
                        List.of(),
                        Optional.of(new CorePluginManagement.StartupMetrics(142L, 3L, 18L, "init=120"))),
                new CorePluginManagement.PluginInfo(
                        "mid.plugin",
                        "Mid",
                        "1.0.0",
                        "",
                        "ENABLED",
                        "ENABLED",
                        false,
                        Optional.empty(),
                        "workflow",
                        List.of(),
                        List.of(),
                        Optional.of(new CorePluginManagement.StartupMetrics(25L, 1L, 4L, "init=20"))),
                new CorePluginManagement.PluginInfo(
                        "disabled.plugin",
                        "Disabled",
                        "1.0.0",
                        "",
                        "DISABLED",
                        "DISABLED",
                        false,
                        Optional.empty(),
                        "other",
                        List.of())));

        assertEquals("-", model.getValueAt(0, PluginManagementWindows.PluginTableModel.COLUMN_STARTUP_TIME));
        assertEquals("0 ms", model.getValueAt(1, PluginManagementWindows.PluginTableModel.COLUMN_STARTUP_TIME));
        assertEquals("142 ms", model.getValueAt(2, PluginManagementWindows.PluginTableModel.COLUMN_STARTUP_TIME));
        assertEquals("25 ms", model.getValueAt(3, PluginManagementWindows.PluginTableModel.COLUMN_STARTUP_TIME));
        assertEquals("-", model.getValueAt(4, PluginManagementWindows.PluginTableModel.COLUMN_STARTUP_TIME));

        final TableRowSorter<PluginManagementWindows.PluginTableModel> sorter = new TableRowSorter<>(model);
        PluginManagementWindows.configurePluginTableSorter(sorter);

        // Descending: slowest first (142 ms -> 25 ms -> 0 ms), missing rows pinned at bottom.
        sorter.setSortKeys(List.of(new javax.swing.RowSorter.SortKey(
                PluginManagementWindows.PluginTableModel.COLUMN_STARTUP_TIME, javax.swing.SortOrder.DESCENDING)));
        assertEquals(
                "142 ms",
                model.getValueAt(
                        sorter.convertRowIndexToModel(0),
                        PluginManagementWindows.PluginTableModel.COLUMN_STARTUP_TIME));
        assertEquals(
                "25 ms",
                model.getValueAt(
                        sorter.convertRowIndexToModel(1),
                        PluginManagementWindows.PluginTableModel.COLUMN_STARTUP_TIME));
        assertEquals(
                "0 ms",
                model.getValueAt(
                        sorter.convertRowIndexToModel(2),
                        PluginManagementWindows.PluginTableModel.COLUMN_STARTUP_TIME));
        assertEquals(
                "-",
                model.getValueAt(
                        sorter.convertRowIndexToModel(3),
                        PluginManagementWindows.PluginTableModel.COLUMN_STARTUP_TIME));
        assertEquals(
                "-",
                model.getValueAt(
                        sorter.convertRowIndexToModel(4),
                        PluginManagementWindows.PluginTableModel.COLUMN_STARTUP_TIME));

        // Ascending: fastest first (0 ms -> 25 ms -> 142 ms), missing rows still pinned at bottom.
        sorter.setSortKeys(List.of(new javax.swing.RowSorter.SortKey(
                PluginManagementWindows.PluginTableModel.COLUMN_STARTUP_TIME, javax.swing.SortOrder.ASCENDING)));
        assertEquals(
                "0 ms",
                model.getValueAt(
                        sorter.convertRowIndexToModel(0),
                        PluginManagementWindows.PluginTableModel.COLUMN_STARTUP_TIME));
        assertEquals(
                "25 ms",
                model.getValueAt(
                        sorter.convertRowIndexToModel(1),
                        PluginManagementWindows.PluginTableModel.COLUMN_STARTUP_TIME));
        assertEquals(
                "142 ms",
                model.getValueAt(
                        sorter.convertRowIndexToModel(2),
                        PluginManagementWindows.PluginTableModel.COLUMN_STARTUP_TIME));
        assertEquals(
                "-",
                model.getValueAt(
                        sorter.convertRowIndexToModel(3),
                        PluginManagementWindows.PluginTableModel.COLUMN_STARTUP_TIME));
        assertEquals(
                "-",
                model.getValueAt(
                        sorter.convertRowIndexToModel(4),
                        PluginManagementWindows.PluginTableModel.COLUMN_STARTUP_TIME));
    }

    @Test
    void categoryCellShowsLocalizedLabelForRegisteredAndFallbackCategories() {
        final PluginManagementWindows.PluginTableModel model = new PluginManagementWindows.PluginTableModel(I18N);
        model.setPlugins(List.of(
                row("a.plugin", "A", "modeling", List.of("parameter"), false),
                row("b.plugin", "B", "workflow", List.of("backup"), false),
                row("c.plugin", "C", "other", List.of(), false)));

        assertEquals("Modeling", model.getValueAt(0, PluginManagementWindows.PluginTableModel.COLUMN_CATEGORY));
        assertEquals("Workflow", model.getValueAt(1, PluginManagementWindows.PluginTableModel.COLUMN_CATEGORY));
        assertEquals("Other", model.getValueAt(2, PluginManagementWindows.PluginTableModel.COLUMN_CATEGORY));
    }

    @Test
    void pluginRowFilterMatchesCategoryIdAndTagsEvenWithoutIdOrTagsColumns() {
        final PluginManagementWindows.PluginTableModel model = new PluginManagementWindows.PluginTableModel(I18N);
        model.setPlugins(List.of(
                row("dev.turboism.alpha", "Alpha", "modeling", List.of("parameter", "batch-edit"), false),
                row("dev.turboism.beta", "Beta", "workflow", List.of("backup"), false)));
        final TableRowSorter<PluginManagementWindows.PluginTableModel> sorter = new TableRowSorter<>(model);

        sorter.setRowFilter(PluginManagementWindows.createPluginRowFilter("Modeling", 0));
        assertEquals(1, sorter.getViewRowCount());

        sorter.setRowFilter(PluginManagementWindows.createPluginRowFilter("dev.turboism.alpha", 0));
        assertEquals(1, sorter.getViewRowCount());

        sorter.setRowFilter(PluginManagementWindows.createPluginRowFilter("batch-edit", 0));
        assertEquals(1, sorter.getViewRowCount());

        sorter.setRowFilter(PluginManagementWindows.createPluginRowFilter("backup", 0));
        assertEquals(1, sorter.getViewRowCount());

        sorter.setRowFilter(PluginManagementWindows.createPluginRowFilter("absent", 0));
        assertEquals(0, sorter.getViewRowCount());
    }

    @Test
    void statusColumnCombinesEffectiveStateAndStagedAutoUpdateVersion() {
        final PluginManagementWindows.PluginTableModel model = new PluginManagementWindows.PluginTableModel(I18N);
        model.setPlugins(List.of(new CorePluginManagement.PluginInfo(
                "dev.turboism.plugin.mcp",
                "MCP",
                "0.1.0",
                "",
                "ENABLED",
                "ENABLED",
                false,
                Optional.of("UPDATE (0.2.0)"),
                "integration",
                List.of("mcp"),
                List.of(new CorePluginManagement.Author("Turboism", Optional.empty())))));

        assertEquals(
                "Enabled · Pending update (0.2.0)",
                model.getValueAt(0, PluginManagementWindows.PluginTableModel.COLUMN_STATUS));
    }

    @Test
    void pluginRowFilterMatchesAllStatusFilterCategoriesAndFailureStates() {
        final PluginManagementWindows.PluginTableModel model = new PluginManagementWindows.PluginTableModel(I18N);
        model.setPlugins(List.of(
                row("core", "Core", "system", List.of(), true),
                new CorePluginManagement.PluginInfo(
                        "disabled.plugin",
                        "Disabled Plugin",
                        "1.0.0",
                        "",
                        "DISABLED",
                        "DISABLED",
                        false,
                        Optional.empty(),
                        "modeling",
                        List.of()),
                new CorePluginManagement.PluginInfo(
                        "failed.plugin",
                        "Failed Plugin",
                        "1.0.0",
                        "",
                        "DEPENDENCY_FAILED",
                        "ENABLED",
                        false,
                        Optional.empty(),
                        "modeling",
                        List.of()),
                new CorePluginManagement.PluginInfo(
                        "pending.plugin",
                        "Pending Plugin",
                        "1.0.0",
                        "",
                        "ENABLED",
                        "DISABLED",
                        false,
                        Optional.empty(),
                        "workflow",
                        List.of()),
                new CorePluginManagement.PluginInfo(
                        "update.plugin",
                        "Update Plugin",
                        "1.0.0",
                        "",
                        "ENABLED",
                        "ENABLED",
                        false,
                        Optional.of("UPDATE (2.0.0)"),
                        "workflow",
                        List.of())));
        final TableRowSorter<PluginManagementWindows.PluginTableModel> sorter = new TableRowSorter<>(model);

        sorter.setRowFilter(
                PluginManagementWindows.createPluginRowFilter("", 0, PluginManagementWindows.STATUS_FILTER_ENABLED));
        assertEquals(2, sorter.getViewRowCount());

        sorter.setRowFilter(
                PluginManagementWindows.createPluginRowFilter("", 0, PluginManagementWindows.STATUS_FILTER_DISABLED));
        assertEquals(2, sorter.getViewRowCount());

        sorter.setRowFilter(
                PluginManagementWindows.createPluginRowFilter("", 0, PluginManagementWindows.STATUS_FILTER_FAILED));
        assertEquals(1, sorter.getViewRowCount());
        assertEquals(
                "failed.plugin", model.plugin(sorter.convertRowIndexToModel(0)).id());

        sorter.setRowFilter(
                PluginManagementWindows.createPluginRowFilter("", 0, PluginManagementWindows.STATUS_FILTER_PENDING));
        assertEquals(2, sorter.getViewRowCount());

        for (final String failedState : List.of(
                "LOAD_FAILED",
                "ENABLE_FAILED",
                "DISABLE_FAILED",
                "DEPENDENCY_FAILED",
                "PERMISSION_DENIED",
                "INVALID_DESCRIPTOR",
                "CLASSLOADER_FAILED",
                "SHUTDOWN_FAILED",
                "WORKER_CRASHED",
                "DEPENDENCY_CRASHED")) {
            assertTrue(PluginManagementWindows.isFailedState(failedState), failedState);
        }
        assertFalse(PluginManagementWindows.isFailedState("SHUTDOWN"));
        assertFalse(PluginManagementWindows.isFailedState("ENABLED"));
    }

    @Test
    void crashStatesAndFailureDiagnosticsFilterSearchAndRenderEscapedTooltips() {
        final PluginManagementWindows.PluginTableModel model = new PluginManagementWindows.PluginTableModel(I18N);
        final CorePluginManagement.PluginInfo healthy = row("healthy.plugin", "Healthy", "modeling", List.of(), false);
        final CorePluginManagement.PluginInfo workerCrashed = new CorePluginManagement.PluginInfo(
                "worker.plugin",
                "Worker Plugin",
                "1.0.0",
                "",
                "WORKER_CRASHED",
                "ENABLED",
                false,
                Optional.empty(),
                "workflow",
                List.of("python"),
                List.of(),
                Optional.empty(),
                Optional.of(CorePluginManagement.FailureDiagnostic.from(
                        "WORKER_CRASHED", "Process <exited> with code 1\nstderr: ImportError <foo>")));
        final CorePluginManagement.PluginInfo depCrashed = new CorePluginManagement.PluginInfo(
                "dep.crashed",
                "Dependent Plugin",
                "1.0.0",
                "",
                "DEPENDENCY_CRASHED",
                "ENABLED",
                false,
                Optional.empty(),
                "workflow",
                List.of(),
                List.of(),
                Optional.empty(),
                Optional.of(new CorePluginManagement.FailureDiagnostic(
                        "DEPENDENCY_CRASHED", "Upstream dependency worker.plugin crashed")));
        model.setPlugins(List.of(healthy, workerCrashed, depCrashed));

        assertEquals("Worker crashed", PluginManagementWindows.localizeState(I18N, "WORKER_CRASHED"));
        assertEquals("Dependency crashed", PluginManagementWindows.localizeState(I18N, "DEPENDENCY_CRASHED"));

        final TableRowSorter<PluginManagementWindows.PluginTableModel> sorter = new TableRowSorter<>(model);
        sorter.setRowFilter(
                PluginManagementWindows.createPluginRowFilter("", 0, PluginManagementWindows.STATUS_FILTER_FAILED));
        assertEquals(2, sorter.getViewRowCount());

        sorter.setRowFilter(PluginManagementWindows.createPluginRowFilter("ImportError", 0));
        assertEquals(1, sorter.getViewRowCount());
        assertEquals(
                "worker.plugin", model.plugin(sorter.convertRowIndexToModel(0)).id());

        sorter.setRowFilter(PluginManagementWindows.createPluginRowFilter("DEPENDENCY_CRASHED", 0));
        assertEquals(1, sorter.getViewRowCount());
        assertEquals(
                "dep.crashed", model.plugin(sorter.convertRowIndexToModel(0)).id());

        final javax.swing.JTable table = new javax.swing.JTable(model);
        dev.turboism.shell.management.PluginTableSupport.configurePluginTableColumns(table);
        final javax.swing.table.TableCellRenderer statusRenderer = table.getColumnModel()
                .getColumn(PluginManagementWindows.PluginTableModel.COLUMN_STATUS)
                .getCellRenderer();

        final javax.swing.JLabel healthyCell = (javax.swing.JLabel) statusRenderer.getTableCellRendererComponent(
                table,
                model.getValueAt(0, PluginManagementWindows.PluginTableModel.COLUMN_STATUS),
                false,
                false,
                0,
                PluginManagementWindows.PluginTableModel.COLUMN_STATUS);
        assertEquals("Enabled", healthyCell.getText());
        assertEquals(null, healthyCell.getToolTipText());

        final javax.swing.JLabel crashedCell = (javax.swing.JLabel) statusRenderer.getTableCellRendererComponent(
                table,
                model.getValueAt(1, PluginManagementWindows.PluginTableModel.COLUMN_STATUS),
                false,
                false,
                1,
                PluginManagementWindows.PluginTableModel.COLUMN_STATUS);
        assertTrue(crashedCell.getText().contains("Worker crashed"));
        assertTrue(crashedCell.getText().startsWith("⚠ "));
        assertTrue(crashedCell.getToolTipText().contains("Process &lt;exited&gt; with code 1"));
        assertFalse(crashedCell.getToolTipText().contains("<exited>"));
    }

    @Test
    void enabledCheckboxColumnIsEditableOnlyForNonCoreWhenNotBusy() {
        final java.util.concurrent.atomic.AtomicBoolean busy = new java.util.concurrent.atomic.AtomicBoolean(false);
        final java.util.List<String> toggled = new java.util.ArrayList<>();
        final PluginManagementWindows.PluginTableModel model = new PluginManagementWindows.PluginTableModel(
                I18N, busy::get, (plugin, enabled) -> toggled.add(plugin.id() + "=" + enabled));
        model.setPlugins(List.of(
                row("core", "Core", "system", List.of(), true),
                row("a.plugin", "Plugin A", "modeling", List.of(), false)));

        assertFalse(model.isCellEditable(0, PluginManagementWindows.PluginTableModel.COLUMN_ENABLED));
        assertTrue(model.isCellEditable(1, PluginManagementWindows.PluginTableModel.COLUMN_ENABLED));
        assertFalse(model.isCellEditable(1, PluginManagementWindows.PluginTableModel.COLUMN_NAME));

        model.setValueAt(Boolean.FALSE, 0, PluginManagementWindows.PluginTableModel.COLUMN_ENABLED);
        assertTrue(toggled.isEmpty(), "Core plugin must ignore inline toggle");

        model.setValueAt(Boolean.FALSE, 1, PluginManagementWindows.PluginTableModel.COLUMN_ENABLED);
        assertEquals(List.of("a.plugin=false"), toggled);

        busy.set(true);
        assertFalse(model.isCellEditable(1, PluginManagementWindows.PluginTableModel.COLUMN_ENABLED));
    }

    @Test
    void statusColumnCombinesLifecycleStatesDesiredStateAndPendingOperationsWithFallbackForUnknownTokens() {
        final PluginManagementWindows.PluginTableModel model = new PluginManagementWindows.PluginTableModel(I18N);
        model.setPlugins(List.of(
                new CorePluginManagement.PluginInfo(
                        "a.plugin",
                        "Alpha",
                        "1.0.0",
                        "",
                        "ENABLED",
                        "DISABLED",
                        false,
                        Optional.of("UNINSTALL"),
                        "modeling",
                        List.of()),
                new CorePluginManagement.PluginInfo(
                        "b.plugin",
                        "Beta",
                        "1.0.0",
                        "",
                        "NOT_INSTALLED",
                        "ENABLED",
                        false,
                        Optional.of("INSTALL"),
                        "workflow",
                        List.of()),
                new CorePluginManagement.PluginInfo(
                        "c.plugin",
                        "Gamma",
                        "1.0.0",
                        "",
                        "CUSTOM_UNKNOWN_STATE",
                        "ANOTHER_UNKNOWN",
                        false,
                        Optional.of("CUSTOM_PENDING"),
                        "other",
                        List.of())));

        assertEquals(
                "Enabled · After restart: Disabled · Pending uninstall",
                model.getValueAt(0, PluginManagementWindows.PluginTableModel.COLUMN_STATUS));
        assertEquals(
                "Not installed · After restart: Enabled · Pending install",
                model.getValueAt(1, PluginManagementWindows.PluginTableModel.COLUMN_STATUS));
        assertEquals(
                "CUSTOM_UNKNOWN_STATE · After restart: ANOTHER_UNKNOWN · CUSTOM_PENDING",
                model.getValueAt(2, PluginManagementWindows.PluginTableModel.COLUMN_STATUS));
    }
}
