package dev.turboism.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.internal.core.KeybindingService;
import dev.turboism.internal.core.KeybindingService.Row;
import dev.turboism.internal.core.KeybindingService.Scope;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.Registration;
import java.awt.Color;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/** Verifies conflict winner rendering, empty states, full-row double-click, inline errors, and i18n in KeybindingsWindow. */
class KeybindingsWindowTest {

    private static final List<String> ALL_BUNDLES = List.of(
            "META-INF/turboism/i18n/messages.properties",
            "META-INF/turboism/i18n/messages_en.properties",
            "META-INF/turboism/i18n/messages_ja.properties",
            "META-INF/turboism/i18n/messages_ko.properties",
            "META-INF/turboism/i18n/messages_zh_Hans.properties",
            "META-INF/turboism/i18n/messages_zh_Hant.properties");

    private static final List<Row> SAMPLE_ROWS = List.of(
            new Row(
                    "plugin:dev.example/run",
                    Scope.PLUGIN,
                    "Example Plugin",
                    "Run Action",
                    "dev.example",
                    "run",
                    "Ctrl+S",
                    "",
                    "Ctrl+S",
                    false,
                    false,
                    false,
                    ""),
            new Row(
                    "plugin:dev.other/export",
                    Scope.PLUGIN,
                    "Other Plugin",
                    "Export Model",
                    "dev.other",
                    "export",
                    "Ctrl+S",
                    "",
                    "Ctrl+S",
                    false,
                    true,
                    false,
                    "Example Plugin: Run Action"),
            new Row(
                    "native:save",
                    Scope.NATIVE,
                    "",
                    "Save",
                    "",
                    "",
                    "",
                    "Ctrl+S",
                    "Ctrl+S",
                    false,
                    true,
                    false,
                    "Example Plugin: Run Action"),
            new Row("native:undo", Scope.NATIVE, "", "Undo", "", "", "", "Ctrl+Z", "Ctrl+Z", false, false, false, ""));

    @Test
    void allSixBundlesDefineResetLabelsEmptyStatesAndConflictTemplates() throws Exception {
        for (final String path : ALL_BUNDLES) {
            final Properties props = loadProperties(path);
            final String clearLabel = props.getProperty("keybindings.clear");
            assertNotNull(clearLabel, path + " must define keybindings.clear");
            assertFalse(clearLabel.isBlank(), path + " keybindings.clear must not be blank");
            assertFalse("Clear".equalsIgnoreCase(clearLabel), path + " must not label reset button as Clear");
            assertFalse("解除".equals(clearLabel), path + " must not label reset button as 解除");
            assertFalse("지우기".equals(clearLabel), path + " must not label reset button as 지우기");
            assertFalse("清除".equals(clearLabel), path + " must not label reset button as 清除");

            assertTrue(
                    props.getProperty("keybindings.conflict.with", "").contains("{0}"),
                    path + " keybindings.conflict.with must be parameterized");
            assertTrue(
                    props.getProperty("keybindings.row.conflict.with.tooltip", "")
                            .contains("{0}"),
                    path + " keybindings.row.conflict.with.tooltip must be parameterized");
            assertFalse(props.getProperty("keybindings.empty", "").isBlank(), path + " must define keybindings.empty");
            assertFalse(
                    props.getProperty("keybindings.empty.filtered", "").isBlank(),
                    path + " must define keybindings.empty.filtered");
            assertFalse(
                    props.getProperty("common.clear-filters", "").isBlank(),
                    path + " must define common.clear-filters");
        }
    }

    @Test
    void conflictColumnAndTooltipsShowWinnerAndCombineNativeHostKey() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");
        final PluginLocalization i18n =
                loadLocalization("META-INF/turboism/i18n/messages_en.properties", Locale.ENGLISH);
        final StubKeybindingService service = new StubKeybindingService(SAMPLE_ROWS);
        final KeybindingsWindow window = new KeybindingsWindow(i18n, service, (owner, title) -> null);

        SwingUtilities.invokeAndWait(() -> {
            final JDialog dialog = window.createDialog();
            try {
                window.refresh();
                dialog.setSize(860, 520);
                dialog.doLayout();
                final JTable table = (JTable) get(window, "table");
                final JButton resetButton = (JButton) get(window, "clear");
                assertEquals("Reset", resetButton.getText());

                // Conflict column values
                assertEquals("", table.getValueAt(0, 3));
                assertEquals("Conflict: Example Plugin: Run Action", table.getValueAt(1, 3));
                assertEquals("Conflict: Example Plugin: Run Action", table.getValueAt(2, 3));
                assertEquals("", table.getValueAt(3, 3));

                // Tooltips: conflicted plugin row names winner
                final String pluginConflictTip = tooltipAtRow(table, 1);
                assertTrue(pluginConflictTip.contains("Example Plugin: Run Action"), pluginConflictTip);

                // Tooltips: conflicted native row includes BOTH forwarded host key and winning command
                final String nativeConflictTip = tooltipAtRow(table, 2);
                assertTrue(nativeConflictTip.contains("Ctrl+S"), nativeConflictTip);
                assertTrue(nativeConflictTip.contains("Example Plugin: Run Action"), nativeConflictTip);

                // Tooltips: non-conflicted native row shows host key only
                final String nativePlainTip = tooltipAtRow(table, 3);
                assertTrue(nativePlainTip.contains("Ctrl+Z"), nativePlainTip);
                assertFalse(nativePlainTip.contains("Conflict"), nativePlainTip);
            } finally {
                dialog.dispose();
            }
        });
    }

    @Test
    void filteringShowsEmptyStateWithWorkingClearFiltersAndBaseEmptyState() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");
        final PluginLocalization i18n =
                loadLocalization("META-INF/turboism/i18n/messages_en.properties", Locale.ENGLISH);
        final StubKeybindingService service = new StubKeybindingService(SAMPLE_ROWS);
        final KeybindingsWindow window = new KeybindingsWindow(i18n, service, (owner, title) -> null);

        SwingUtilities.invokeAndWait(() -> {
            final JDialog dialog = window.createDialog();
            try {
                window.refresh();
                final JTable table = (JTable) get(window, "table");
                final JTextField filterField = (JTextField) get(window, "filterField");
                final TableEmptyState emptyState = (TableEmptyState) get(window, "tableEmptyState");

                assertEquals(4, table.getRowCount());
                assertFalse(emptyState.isShowingEmpty());

                // Non-matching filter shows filtered empty state with Clear filters button
                filterField.setText("does-not-match-anything");
                assertEquals(0, table.getRowCount());
                assertTrue(emptyState.isShowingEmpty());
                assertEquals("No keybindings match the current filter.", emptyState.currentMessage());
                assertTrue(emptyState.actionButton().isVisible());
                assertEquals("Clear filters", emptyState.actionButton().getText());

                // Clicking Clear filters restores all rows
                emptyState.actionButton().doClick();
                assertEquals("", filterField.getText());
                assertEquals(4, table.getRowCount());
                assertFalse(emptyState.isShowingEmpty());

                // Empty snapshot shows base empty state without Clear filters button
                service.rows = List.of();
                window.refresh();
                assertTrue(emptyState.isShowingEmpty());
                assertEquals("No keybindings are currently available.", emptyState.currentMessage());
                assertFalse(emptyState.actionButton().isVisible());
            } finally {
                dialog.dispose();
            }
        });
    }

    @Test
    void doubleClickingAnyColumnOpensCaptureDialogAndBindsShortcut() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");
        final PluginLocalization i18n =
                loadLocalization("META-INF/turboism/i18n/messages_en.properties", Locale.ENGLISH);
        final StubKeybindingService service = new StubKeybindingService(SAMPLE_ROWS);
        final AtomicInteger captures = new AtomicInteger();
        final KeybindingsWindow window = new KeybindingsWindow(i18n, service, (owner, title) -> {
            final int count = captures.incrementAndGet();
            return "F" + count;
        });

        SwingUtilities.invokeAndWait(() -> {
            final JDialog dialog = window.createDialog();
            try {
                window.refresh();
                dialog.setSize(860, 520);
                dialog.doLayout();
                final JTable table = (JTable) get(window, "table");
                table.setSize(820, 360);
                table.doLayout();

                for (int col = 0; col < 4; col++) {
                    final Rectangle cell = table.getCellRect(0, col, false);
                    final MouseEvent doubleClick = new MouseEvent(
                            table,
                            MouseEvent.MOUSE_CLICKED,
                            System.currentTimeMillis(),
                            MouseEvent.BUTTON1_DOWN_MASK,
                            cell.x + Math.max(1, cell.width / 2),
                            cell.y + Math.max(1, cell.height / 2),
                            2,
                            false,
                            MouseEvent.BUTTON1);
                    for (final var listener : table.getMouseListeners()) {
                        listener.mouseClicked(doubleClick);
                    }
                }

                assertEquals(4, captures.get(), "double-clicking each of the 4 columns should invoke capture");
                assertEquals(
                        List.of(
                                "plugin:dev.example/run=F1",
                                "plugin:dev.example/run=F2",
                                "plugin:dev.example/run=F3",
                                "plugin:dev.example/run=F4"),
                        service.boundCalls);
            } finally {
                dialog.dispose();
            }
        });
    }

    @Test
    void mutationAndAddNativeFailuresRenderInlineInActionFeedbackWithoutRawDiagnostics() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");
        final PluginLocalization i18n =
                loadLocalization("META-INF/turboism/i18n/messages_en.properties", Locale.ENGLISH);
        final StubKeybindingService service = new StubKeybindingService(SAMPLE_ROWS);
        service.failMutations = true;
        final KeybindingsWindow window = new KeybindingsWindow(i18n, service, (owner, title) -> null);

        SwingUtilities.invokeAndWait(() -> {
            final JDialog dialog = window.createDialog();
            try {
                window.refresh();
                final JTable table = (JTable) get(window, "table");
                final JButton resetButton = (JButton) get(window, "clear");
                final ActionFeedback feedback = (ActionFeedback) get(window, "feedback");

                final Color expectedErrorColor = ShellThemeTokens.errorForeground(ShellThemeTokens.isDark(feedback));

                // Trigger RuntimeException via mutate() (Reset button)
                table.setRowSelectionInterval(0, 0);
                resetButton.doClick();
                assertEquals("The keybinding change could not be applied.", feedback.statusText());
                assertFalse(feedback.statusText().contains("IllegalStateException"));
                assertFalse(feedback.statusText().contains("secret-internal-detail"));
                assertEquals(expectedErrorColor, feedback.statusLabel().getForeground());

                // Reset feedback back to idle and trigger RuntimeException via addNativeCommand path
                feedback.showIdle("idle");
                window.applyAddNativeCommand("Custom", "Ctrl+Shift+K");
                assertEquals("The keybinding change could not be applied.", feedback.statusText());
                assertFalse(feedback.statusText().contains("IllegalArgumentException"));
                assertFalse(feedback.statusText().contains("raw-native-diagnostic"));
                assertEquals(expectedErrorColor, feedback.statusLabel().getForeground());
            } finally {
                dialog.dispose();
            }
        });
    }

    private static String tooltipAtRow(final JTable table, final int row) {
        final Rectangle rect = table.getCellRect(row, 1, false);
        final Point pt = new Point(rect.x + 2, rect.y + 2);
        return table.getToolTipText(new MouseEvent(table, MouseEvent.MOUSE_MOVED, 0, 0, pt.x, pt.y, 0, false));
    }

    private static Object get(final Object target, final String fieldName) {
        try {
            final Field field = target.getClass().getDeclaredField(fieldName);
            field.setAccessible(true);
            return field.get(target);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }

    private static Properties loadProperties(final String resourcePath) throws Exception {
        final Properties props = new Properties();
        try (InputStream in = KeybindingsWindowTest.class.getClassLoader().getResourceAsStream(resourcePath)) {
            assertNotNull(in, "Missing resource: " + resourcePath);
            props.load(new InputStreamReader(in, StandardCharsets.UTF_8));
        }
        return props;
    }

    private static PluginLocalization loadLocalization(final String resourcePath, final Locale locale)
            throws Exception {
        final Properties props = loadProperties(resourcePath);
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

    private static final class StubKeybindingService implements KeybindingService {
        List<Row> rows;
        boolean failMutations;
        final List<String> boundCalls = new ArrayList<>();

        StubKeybindingService(final List<Row> rows) {
            this.rows = rows;
        }

        @Override
        public List<Row> snapshot() {
            return rows;
        }

        @Override
        public void bind(final String rowId, final String keystroke) {
            if (failMutations) throw new IllegalStateException("secret-internal-detail");
            boundCalls.add(rowId + "=" + keystroke);
        }

        @Override
        public void disable(final String rowId) {
            if (failMutations) throw new IllegalStateException("secret-internal-detail");
        }

        @Override
        public void reset(final String rowId) {
            if (failMutations) throw new IllegalStateException("secret-internal-detail");
        }

        @Override
        public void setNativeStroke(final String rowId, final String nativeStroke) {
            if (failMutations) throw new IllegalStateException("secret-internal-detail");
        }

        @Override
        public String addNativeCommand(final String label, final String nativeStroke) {
            if (failMutations) throw new IllegalArgumentException("raw-native-diagnostic");
            return "native:custom";
        }

        @Override
        public void removeRow(final String rowId) {
            if (failMutations) throw new IllegalStateException("secret-internal-detail");
        }

        @Override
        public Registration suspendInterception() {
            return () -> {};
        }
    }
}
