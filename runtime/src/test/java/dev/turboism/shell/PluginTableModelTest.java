package dev.turboism.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;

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
                case "plugins.column.author" -> "Author";
                case "plugins.column.category" -> "Category";
                case "plugins.column.tags" -> "Tags";
                case "plugin.category.modeling" -> "Modeling";
                case "plugin.category.workflow" -> "Workflow";
                case "plugin.category.system" -> "System";
                case "plugin.category.other" -> "Other";
                case "plugins.core" -> "Core";
                case "plugins.column.id" -> "ID";
                case "plugins.column.runtime" -> "Runtime";
                case "plugins.runtime.java" -> "Java";
                case "plugins.runtime.python" -> "Python";
                default -> "?" + key;
            };
        }

        @Override
        public String format(final String key, final Object... arguments) {
            return text(key);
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
        sorter.setRowFilter(RowFilter.regexFilter("Plugin A", 0));
        assertEquals(1, sorter.getViewRowCount());
        assertEquals(2, model.installedPluginCount());

        model.setPlugins(List.of(row("core", "Core", "system", List.of(), true)));
        assertEquals(0, model.installedPluginCount());
    }

    @Test
    void tableShowsDisplayNameAlongsideIdentifierAndAuthors() {
        final PluginManagementWindows.PluginTableModel model = new PluginManagementWindows.PluginTableModel(I18N);
        model.setPlugins(List.of(row("a.plugin", "Localized A", "modeling", List.of("parameter"), false)));

        assertEquals(10, model.getColumnCount());
        assertEquals("ID", model.getColumnName(1));
        assertEquals("Runtime", model.getColumnName(2));
        assertEquals("Author", model.getColumnName(3));
        assertEquals("Category", model.getColumnName(8));
        assertEquals("Tags", model.getColumnName(9));
        assertEquals("Localized A", model.getValueAt(0, 0));
        assertEquals("a.plugin", model.getValueAt(0, 1));
        assertEquals("Java", model.getValueAt(0, 2));
        assertEquals("First Author, Second Author", model.getValueAt(0, 3));
    }

    @Test
    void categoryCellShowsLocalizedLabelForRegisteredAndFallbackCategories() {
        final PluginManagementWindows.PluginTableModel model = new PluginManagementWindows.PluginTableModel(I18N);
        model.setPlugins(List.of(
                row("a.plugin", "A", "modeling", List.of("parameter"), false),
                row("b.plugin", "B", "workflow", List.of("backup"), false),
                row("c.plugin", "C", "other", List.of(), false)));

        assertEquals("Modeling", model.getValueAt(0, 8));
        assertEquals("Workflow", model.getValueAt(1, 8));
        assertEquals("Other", model.getValueAt(2, 8));
        assertEquals("parameter", model.getValueAt(0, 9));
        assertEquals("backup", model.getValueAt(1, 9));
        assertEquals("", model.getValueAt(2, 9));
    }

    @Test
    void existingRowFilterMatchesCategoryAndTagsCells() {
        final PluginManagementWindows.PluginTableModel model = new PluginManagementWindows.PluginTableModel(I18N);
        model.setPlugins(List.of(
                row("a.plugin", "Alpha", "modeling", List.of("parameter", "batch-edit"), false),
                row("b.plugin", "Beta", "workflow", List.of("backup"), false)));
        final TableRowSorter<PluginManagementWindows.PluginTableModel> sorter = new TableRowSorter<>(model);

        sorter.setRowFilter(RowFilter.regexFilter("(?i)" + java.util.regex.Pattern.quote("Modeling")));
        assertEquals(1, sorter.getViewRowCount());

        sorter.setRowFilter(RowFilter.regexFilter("(?i)" + java.util.regex.Pattern.quote("batch-edit")));
        assertEquals(1, sorter.getViewRowCount());

        sorter.setRowFilter(RowFilter.regexFilter("(?i)" + java.util.regex.Pattern.quote("backup")));
        assertEquals(1, sorter.getViewRowCount());

        sorter.setRowFilter(RowFilter.regexFilter("(?i)" + java.util.regex.Pattern.quote("absent")));
        assertEquals(0, sorter.getViewRowCount());
    }

    @Test
    void pendingColumnShowsStagedAutoUpdateVersion() {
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

        assertEquals("UPDATE (0.2.0)", model.getValueAt(0, 7));
    }
}
