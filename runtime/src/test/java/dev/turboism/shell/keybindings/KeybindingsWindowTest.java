package dev.turboism.shell.keybindings;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.internal.core.KeybindingService;
import dev.turboism.internal.core.KeybindingService.BindingChange;
import dev.turboism.internal.core.KeybindingService.ChangeKind;
import dev.turboism.internal.core.KeybindingService.ProfileImportPreview;
import dev.turboism.internal.core.KeybindingService.ProfileValidationError;
import dev.turboism.internal.core.KeybindingService.ProfileValidationException;
import dev.turboism.internal.core.KeybindingService.Row;
import dev.turboism.internal.core.KeybindingService.Scope;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.shell.shared.ActionFeedback;
import dev.turboism.shell.shared.ShellThemeTokens;
import dev.turboism.shell.shared.TableEmptyState;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.KeyboardFocusManager;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.WindowEvent;
import java.awt.event.WindowFocusListener;
import java.awt.event.WindowListener;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.Action;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.WindowConstants;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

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
            for (final String requiredKey : List.of(
                    "keybindings.row.conflict.winner.tooltip",
                    "keybindings.record-keys",
                    "keybindings.record-keys.tooltip",
                    "keybindings.conflicts-only",
                    "keybindings.conflicts-only.tooltip",
                    "keybindings.bind.conflict.title",
                    "keybindings.bind.conflict.message",
                    "keybindings.reset-all",
                    "keybindings.reset-all.tooltip",
                    "keybindings.reset-all.title",
                    "keybindings.reset-all.confirm",
                    "keybindings.import",
                    "keybindings.import.tooltip",
                    "keybindings.import.title",
                    "keybindings.import.busy",
                    "keybindings.import.applying",
                    "keybindings.import.preview.title",
                    "keybindings.import.preview.apply",
                    "keybindings.import.preview.cancel",
                    "keybindings.import.preview.no-changes",
                    "keybindings.import.preview.conflicts-warning",
                    "keybindings.import.preview.section.plugin",
                    "keybindings.import.preview.section.native",
                    "keybindings.import.preview.section.custom",
                    "keybindings.import.preview.value.default",
                    "keybindings.import.preview.value.none",
                    "keybindings.import.preview.change.added",
                    "keybindings.import.preview.change.modified",
                    "keybindings.import.preview.change.removed",
                    "keybindings.import.success",
                    "keybindings.import.success.conflicts",
                    "keybindings.import.action.show-conflicts",
                    "keybindings.import.error.title",
                    "keybindings.import.error.symlink-rejected",
                    "keybindings.import.error.blank-content",
                    "keybindings.import.error.too-large",
                    "keybindings.import.error.invalid-json",
                    "keybindings.import.error.unsupported-version",
                    "keybindings.import.error.invalid-entry",
                    "keybindings.import.error.builtin-row-id-conflict",
                    "keybindings.import.error.permission-denied",
                    "keybindings.import.error.io-read",
                    "keybindings.import.error.failed",
                    "keybindings.export",
                    "keybindings.export.tooltip",
                    "keybindings.export.title",
                    "keybindings.export.busy",
                    "keybindings.export.overwrite.title",
                    "keybindings.export.overwrite.confirm",
                    "keybindings.export.success",
                    "keybindings.export.error.title",
                    "keybindings.export.error.permission-denied",
                    "keybindings.export.error.io-write",
                    "keybindings.export.error.failed",
                    "keybindings.profile.file-filter",
                    "keybindings.target.not-found",
                    "keybindings.target.not-found.query")) {
                assertFalse(props.getProperty(requiredKey, "").isBlank(), path + " must define " + requiredKey);
            }
            assertTrue(
                    props.getProperty("keybindings.import.preview.conflicts-warning", "")
                            .contains("{0}"),
                    path + " keybindings.import.preview.conflicts-warning must reference {0}");
            assertTrue(
                    props.getProperty("keybindings.import.success", "").contains("{0}"),
                    path + " keybindings.import.success must reference {0}");
            assertTrue(
                    props.getProperty("keybindings.import.success.conflicts", "")
                                    .contains("{0}")
                            && props.getProperty("keybindings.import.success.conflicts", "")
                                    .contains("{1}"),
                    path + " keybindings.import.success.conflicts must reference {0} and {1}");
            assertTrue(
                    props.getProperty("keybindings.export.overwrite.confirm", "")
                            .contains("{0}"),
                    path + " keybindings.export.overwrite.confirm must reference {0}");
            assertTrue(
                    props.getProperty("keybindings.export.success", "").contains("{0}"),
                    path + " keybindings.export.success must reference {0}");
            assertTrue(
                    props.getProperty("keybindings.bind.conflict.message", "").contains("{0}")
                            && props.getProperty("keybindings.bind.conflict.message", "")
                                    .contains("{1}"),
                    path + " keybindings.bind.conflict.message must reference {0} and {1}");
        }
    }

    @Test
    void conflictColumnAndTooltipsShowCollidingCommandsOnWinningAndShadowedRows() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");
        final PluginLocalization i18n =
                loadLocalization("META-INF/turboism/i18n/messages_en.properties", Locale.ENGLISH);
        final StubKeybindingService service = new StubKeybindingService(SAMPLE_ROWS);
        final KeybindingsWindow window = new KeybindingsWindow(i18n, service, (owner, title) -> null);

        SwingUtilities.invokeAndWait(() -> {
            final JDialog dialog = window.createDialog();
            try {
                window.refresh();
                dialog.setSize(960, 540);
                dialog.doLayout();
                final JTable table = (JTable) get(window, "table");
                final JButton resetButton = (JButton) get(window, "clear");
                assertEquals("Reset", resetButton.getText());

                // Conflict column values list colliding commands on both winning and shadowed rows
                assertEquals("Conflict: Other Plugin: Export Model, Save", table.getValueAt(0, 3));
                assertEquals("Conflict: Example Plugin: Run Action, Save", table.getValueAt(1, 3));
                assertEquals(
                        "Conflict: Example Plugin: Run Action, Other Plugin: Export Model", table.getValueAt(2, 3));
                assertEquals("", table.getValueAt(3, 3));

                // Tooltips: winning row names shadowed peers
                final String winnerTip = tooltipAtRow(table, 0);
                assertTrue(winnerTip.contains("Other Plugin: Export Model"), winnerTip);
                assertTrue(winnerTip.contains("Save"), winnerTip);

                // Tooltips: conflicted plugin row names colliding peers
                final String pluginConflictTip = tooltipAtRow(table, 1);
                assertTrue(pluginConflictTip.contains("Example Plugin: Run Action"), pluginConflictTip);
                assertTrue(pluginConflictTip.contains("Save"), pluginConflictTip);

                // Tooltips: conflicted native row includes BOTH forwarded host key and colliding commands
                final String nativeConflictTip = tooltipAtRow(table, 2);
                assertTrue(nativeConflictTip.contains("Ctrl+S"), nativeConflictTip);
                assertTrue(nativeConflictTip.contains("Example Plugin: Run Action"), nativeConflictTip);
                assertTrue(nativeConflictTip.contains("Other Plugin: Export Model"), nativeConflictTip);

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

    @Test
    void recordKeysAndConflictsOnlyFilterComposeAndCleanUpOnHide() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");
        final PluginLocalization i18n =
                loadLocalization("META-INF/turboism/i18n/messages_en.properties", Locale.ENGLISH);
        final StubKeybindingService service = new StubKeybindingService(SAMPLE_ROWS);
        final KeybindingsWindow window = new KeybindingsWindow(i18n, service, (owner, title) -> null);
        window.setActiveWindowPredicateForTest(Window::isShowing);

        final JDialog[] dialogRef = {null};
        SwingUtilities.invokeAndWait(() -> {
            final JDialog dialog = window.createDialog();
            dialogRef[0] = dialog;
            window.refresh();
            dialog.setVisible(true);
            dialog.toFront();
            dialog.requestFocus();
        });
        Toolkit.getDefaultToolkit().sync();
        SwingUtilities.invokeAndWait(() -> {});
        SwingUtilities.invokeAndWait(() -> {
            final JDialog dialog = dialogRef[0];
            final JTable table = (JTable) get(window, "table");
            final JTextField filterField = (JTextField) get(window, "filterField");
            final JToggleButton recordKeys = (JToggleButton) get(window, "recordKeys");
            final JCheckBox conflictsOnly = (JCheckBox) get(window, "conflictsOnly");

            // Conflicts-only filter keeps all 3 colliding Ctrl+S rows (winner + 2 shadowed) and hides Undo
            conflictsOnly.doClick();
            assertEquals(3, table.getRowCount());

            // Composing text filter + conflicts-only narrows further ("Native" matches only the native Save row)
            filterField.setText("Native");
            assertEquals(1, table.getRowCount());
            assertEquals("Save", table.getValueAt(0, 1));

            // Clear text filter, then activate Record Keys and dispatch Ctrl+Z
            filterField.setText("");
            assertEquals(3, table.getRowCount());
            recordKeys.doClick();
            assertEquals(1, service.activeSuspensions.get());
            final KeyRecordingSession session = window.recordSession();
            assertNotNull(session);

            // Ctrl+Z + Conflicts Only => 0 rows because Undo has no conflict
            final KeyEvent ctrlZ =
                    new KeyEvent(filterField, KeyEvent.KEY_PRESSED, 0L, InputEvent.CTRL_DOWN_MASK, KeyEvent.VK_Z, 'z');
            assertTrue(session.dispatcher().dispatchKeyEvent(ctrlZ));
            assertEquals("Ctrl+Z", filterField.getText());
            assertEquals(0, table.getRowCount());

            // Unchecking Conflicts Only reveals only Undo (matching recorded Ctrl+Z)
            conflictsOnly.doClick();
            assertEquals(1, table.getRowCount());
            assertEquals("Undo", table.getValueAt(0, 1));

            // Hiding the dialog posts COMPONENT_HIDDEN which cleans up session and closes suspension
            dialog.setVisible(false);
        });
        SwingUtilities.invokeAndWait(() -> {
            try {
                final JToggleButton recordKeys = (JToggleButton) get(window, "recordKeys");
                assertEquals(0, service.activeSuspensions.get());
                assertFalse(recordKeys.isSelected());
                assertEquals(null, window.recordSession());
            } finally {
                if (dialogRef[0] != null) {
                    dialogRef[0].dispose();
                }
            }
        });
    }

    @Test
    void bindSelectedPromptsOnCollisionAndRespectsConfirmation() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");
        final PluginLocalization i18n =
                loadLocalization("META-INF/turboism/i18n/messages_en.properties", Locale.ENGLISH);
        final StubKeybindingService service = new StubKeybindingService(SAMPLE_ROWS);
        final AtomicBoolean allowConfirm = new AtomicBoolean(false);
        final AtomicReference<String> lastPrompt = new AtomicReference<>("");
        final KeybindingsWindow window = new KeybindingsWindow(
                i18n,
                service,
                (owner, title) -> "Ctrl+S",
                (owner, title, message) -> {
                    lastPrompt.set(message);
                    return allowConfirm.get();
                },
                (owner, title, message) -> {},
                (owner, title, save) -> null);

        SwingUtilities.invokeAndWait(() -> {
            final JDialog dialog = window.createDialog();
            try {
                window.refresh();
                final JTable table = (JTable) get(window, "table");
                final JButton bindButton = (JButton) get(window, "bind");

                // Select Undo (row 3) and attempt to bind Ctrl+S while declined
                table.setRowSelectionInterval(3, 3);
                bindButton.doClick();
                assertTrue(lastPrompt.get().contains("Ctrl+S"), lastPrompt.get());
                assertTrue(lastPrompt.get().contains("Example Plugin: Run Action"), lastPrompt.get());
                assertTrue(service.boundCalls.isEmpty());

                // Confirming proceeds with bind
                allowConfirm.set(true);
                table.setRowSelectionInterval(3, 3);
                bindButton.doClick();
                assertEquals(List.of("native:undo=Ctrl+S"), service.boundCalls);
            } finally {
                dialog.dispose();
            }
        });
    }

    @Test
    void resetAllAndJsonProfileImportExportRespectConfirmationSizeLimitAndErrors(@TempDir final Path tempDir)
            throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");
        final PluginLocalization i18n =
                loadLocalization("META-INF/turboism/i18n/messages_en.properties", Locale.ENGLISH);
        final StubKeybindingService service = new StubKeybindingService(SAMPLE_ROWS);
        service.exportedJson = "{\"version\":1}";
        final AtomicBoolean confirmReset = new AtomicBoolean(false);
        final AtomicBoolean confirmPreview = new AtomicBoolean(true);
        final List<String> messages = new ArrayList<>();
        final AtomicReference<Path> nextFile = new AtomicReference<>();
        service.nextPreview = new ProfileImportPreview(
                List.of(new BindingChange(
                        Scope.PLUGIN,
                        "dev.example/run",
                        "Example Plugin: Run Action",
                        ChangeKind.MODIFIED,
                        "Ctrl+S",
                        "F6")),
                List.of(),
                List.of(),
                0);
        final KeybindingsWindow window = new KeybindingsWindow(
                i18n,
                service,
                (owner, title) -> null,
                (owner, title, message) -> confirmReset.get(),
                (owner, title, message) -> messages.add(title + ": " + message),
                (owner, title, save) -> nextFile.get(),
                Runnable::run,
                (owner, preview) -> confirmPreview.get());

        final Path exportTarget = tempDir.resolve("exported");
        final Path oversizedFile = tempDir.resolve("too-big.json");
        Files.writeString(oversizedFile, "x".repeat((int) KeybindingService.MAX_PROFILE_BYTES + 10));
        final Path validImport = tempDir.resolve("valid.json");
        Files.writeString(validImport, "{\"version\":1}");

        SwingUtilities.invokeAndWait(() -> {
            final JDialog dialog = window.createDialog();
            try {
                window.refresh();
                final JButton resetAllButton = (JButton) get(window, "resetAll");
                final JButton exportButton = (JButton) get(window, "exportProfile");
                final JButton importButton = (JButton) get(window, "importProfile");
                final ActionFeedback feedback = (ActionFeedback) get(window, "feedback");

                // Reset All declined -> no call
                resetAllButton.doClick();
                assertEquals(0, service.resetAllCalls.get());

                // Reset All confirmed -> calls resetAll()
                confirmReset.set(true);
                resetAllButton.doClick();
                assertEquals(1, service.resetAllCalls.get());

                // Export appends .json when missing, writes exported JSON, and shows success path
                nextFile.set(exportTarget);
                exportButton.doClick();
                final Path written = tempDir.resolve("exported.json");
                assertTrue(Files.exists(written));
                assertTrue(feedback.isSuccessTone());
                assertTrue(feedback.statusText().contains("exported.json"), feedback.statusText());
                try {
                    assertEquals("{\"version\":1}", Files.readString(written, StandardCharsets.UTF_8));
                } catch (Exception failure) {
                    throw new AssertionError(failure);
                }

                // Oversized import is rejected with a message and never calls service
                nextFile.set(oversizedFile);
                importButton.doClick();
                assertTrue(service.importedPayloads.isEmpty());
                assertEquals(1, messages.size());
                assertTrue(messages.get(0).contains("256 KiB"), messages.get(0));
                assertTrue(feedback.isErrorTone());

                // Valid import previews then passes JSON through to service on confirmation
                nextFile.set(validImport);
                importButton.doClick();
                assertEquals(List.of("{\"version\":1}"), service.importedPayloads);
                assertTrue(feedback.isSuccessTone());
            } finally {
                window.close();
                dialog.dispose();
            }
        });
    }

    @Test
    void importPreviewCancellationPreservesBindingsAndPreviewDialogDisablesApplyWhenNoChanges(
            @TempDir final Path tempDir) throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");
        final PluginLocalization i18n =
                loadLocalization("META-INF/turboism/i18n/messages_en.properties", Locale.ENGLISH);
        final StubKeybindingService service = new StubKeybindingService(SAMPLE_ROWS);
        service.nextPreview = new ProfileImportPreview(
                List.of(new BindingChange(
                        Scope.PLUGIN,
                        "dev.example/run",
                        "Example Plugin: Run Action",
                        ChangeKind.MODIFIED,
                        "Ctrl+S",
                        "F6")),
                List.of(),
                List.of(),
                2);
        final Path validImport = tempDir.resolve("profile.json");
        Files.writeString(validImport, "{\"version\":1}");
        final AtomicReference<ProfileImportPreview> capturedPreview = new AtomicReference<>();

        final KeybindingsWindow window = new KeybindingsWindow(
                i18n,
                service,
                (owner, title) -> null,
                (owner, title, message) -> false,
                (owner, title, message) -> {},
                (owner, title, save) -> validImport,
                Runnable::run,
                (owner, preview) -> {
                    capturedPreview.set(preview);
                    return false;
                });

        SwingUtilities.invokeAndWait(() -> {
            final JDialog dialog = window.createDialog();
            try {
                window.refresh();
                final JButton importButton = (JButton) get(window, "importProfile");
                final ActionFeedback feedback = (ActionFeedback) get(window, "feedback");

                importButton.doClick();
                assertNotNull(capturedPreview.get());
                assertTrue(service.importedPayloads.isEmpty(), "cancelled preview must not apply import");
                assertTrue(feedback.isIdleTone());

                // Verify createImportPreviewDialog disables Apply when there are no changes
                final JDialog emptyPreview =
                        window.createImportPreviewDialog(dialog, ProfileImportPreview.empty(), new boolean[] {false});
                try {
                    final JButton apply = findButton(emptyPreview, "Apply changes");
                    assertNotNull(apply);
                    assertFalse(apply.isEnabled(), "Apply button must be disabled when preview has no changes");
                } finally {
                    emptyPreview.dispose();
                }

                // Verify createImportPreviewDialog enables Apply when there are changes
                final JDialog populatedPreview =
                        window.createImportPreviewDialog(dialog, service.nextPreview, new boolean[] {false});
                try {
                    final JButton apply = findButton(populatedPreview, "Apply changes");
                    assertNotNull(apply);
                    assertTrue(apply.isEnabled(), "Apply button must be enabled when preview has changes");
                } finally {
                    populatedPreview.dispose();
                }
            } finally {
                window.close();
                dialog.dispose();
            }
        });
    }

    @Test
    void importWithConflictsShowsSuccessActionButtonThatFiltersConflicts(@TempDir final Path tempDir) throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");
        final PluginLocalization i18n =
                loadLocalization("META-INF/turboism/i18n/messages_en.properties", Locale.ENGLISH);
        final StubKeybindingService service = new StubKeybindingService(SAMPLE_ROWS);
        service.nextPreview = new ProfileImportPreview(
                List.of(new BindingChange(
                        Scope.PLUGIN, "dev.example/run", "Example Plugin: Run Action", ChangeKind.ADDED, "", "Ctrl+S")),
                List.of(),
                List.of(),
                2);
        final Path validImport = tempDir.resolve("conflicts.json");
        Files.writeString(validImport, "{\"version\":1}");

        final KeybindingsWindow window = new KeybindingsWindow(
                i18n,
                service,
                (owner, title) -> null,
                (owner, title, message) -> true,
                (owner, title, message) -> {},
                (owner, title, save) -> validImport,
                Runnable::run,
                (owner, preview) -> true);

        SwingUtilities.invokeAndWait(() -> {
            final JDialog dialog = window.createDialog();
            try {
                window.refresh();
                final JTable table = (JTable) get(window, "table");
                final JCheckBox conflictsOnly = (JCheckBox) get(window, "conflictsOnly");
                final JButton importButton = (JButton) get(window, "importProfile");
                final ActionFeedback feedback = (ActionFeedback) get(window, "feedback");

                assertEquals(4, table.getRowCount());
                importButton.doClick();

                assertTrue(feedback.isSuccessTone());
                assertTrue(feedback.statusText().contains("1"), feedback.statusText());
                assertTrue(feedback.statusText().contains("2"), feedback.statusText());
                assertTrue(feedback.actionButton().isVisible());
                assertEquals("Show conflicts", feedback.actionButton().getText());

                feedback.actionButton().doClick();
                assertTrue(conflictsOnly.isSelected());
                assertEquals(3, table.getRowCount());
            } finally {
                window.close();
                dialog.dispose();
            }
        });
    }

    @Test
    void exportToExistingFilePromptsOverwriteAndRespectsCancellation(@TempDir final Path tempDir) throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");
        final PluginLocalization i18n =
                loadLocalization("META-INF/turboism/i18n/messages_en.properties", Locale.ENGLISH);
        final StubKeybindingService service = new StubKeybindingService(SAMPLE_ROWS);
        service.exportedJson = "{\"version\":1,\"exported\":true}";
        final Path existing = tempDir.resolve("existing.json");
        Files.writeString(existing, "ORIGINAL_CONTENT", StandardCharsets.UTF_8);

        final AtomicBoolean allowOverwrite = new AtomicBoolean(false);
        final AtomicReference<String> overwritePrompt = new AtomicReference<>("");
        final KeybindingsWindow window = new KeybindingsWindow(
                i18n,
                service,
                (owner, title) -> null,
                (owner, title, message) -> {
                    overwritePrompt.set(message);
                    return allowOverwrite.get();
                },
                (owner, title, message) -> {},
                (owner, title, save) -> existing,
                Runnable::run,
                (owner, preview) -> true);

        SwingUtilities.invokeAndWait(() -> {
            final JDialog dialog = window.createDialog();
            try {
                window.refresh();
                final JButton exportButton = (JButton) get(window, "exportProfile");
                final ActionFeedback feedback = (ActionFeedback) get(window, "feedback");

                // Declining overwrite keeps original file untouched
                exportButton.doClick();
                assertTrue(overwritePrompt.get().contains("existing.json"), overwritePrompt.get());
                try {
                    assertEquals("ORIGINAL_CONTENT", Files.readString(existing, StandardCharsets.UTF_8));
                } catch (Exception failure) {
                    throw new AssertionError(failure);
                }
                assertTrue(feedback.isIdleTone());

                // Confirming overwrite replaces file atomically and shows path in success state
                allowOverwrite.set(true);
                exportButton.doClick();
                try {
                    assertEquals(
                            "{\"version\":1,\"exported\":true}", Files.readString(existing, StandardCharsets.UTF_8));
                } catch (Exception failure) {
                    throw new AssertionError(failure);
                }
                assertTrue(feedback.isSuccessTone());
                assertTrue(feedback.statusText().contains("existing.json"), feedback.statusText());
            } finally {
                window.close();
                dialog.dispose();
            }
        });
    }

    @Test
    void importReportsDistinctLocalizedErrorsForSymlinkValidationAndPermissionFailures(@TempDir final Path tempDir)
            throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");
        final PluginLocalization i18n =
                loadLocalization("META-INF/turboism/i18n/messages_en.properties", Locale.ENGLISH);
        final StubKeybindingService service = new StubKeybindingService(SAMPLE_ROWS);
        final List<String> messages = new ArrayList<>();
        final AtomicReference<Path> nextFile = new AtomicReference<>();

        final KeybindingsWindow window = new KeybindingsWindow(
                i18n,
                service,
                (owner, title) -> null,
                (owner, title, message) -> true,
                (owner, title, message) -> messages.add(message),
                (owner, title, save) -> nextFile.get(),
                Runnable::run,
                (owner, preview) -> true);

        final Path target = tempDir.resolve("target.json");
        Files.writeString(target, "{\"version\":1}", StandardCharsets.UTF_8);
        final Path symlink = tempDir.resolve("link.json");
        Files.createSymbolicLink(symlink, target);

        SwingUtilities.invokeAndWait(() -> {
            final JDialog dialog = window.createDialog();
            try {
                window.refresh();
                final JButton importButton = (JButton) get(window, "importProfile");
                final ActionFeedback feedback = (ActionFeedback) get(window, "feedback");

                // Symlink rejected
                nextFile.set(symlink);
                importButton.doClick();
                assertTrue(feedback.isErrorTone());

                // All structured validation error codes produce distinct localized messages
                nextFile.set(target);
                for (final ProfileValidationError error : ProfileValidationError.values()) {
                    service.previewFailure = new ProfileValidationException(error, "detail-" + error);
                    importButton.doClick();
                    assertTrue(feedback.isErrorTone());
                }

                // AccessDeniedException produces permission-denied error
                service.previewFailure = new java.io.UncheckedIOException(new AccessDeniedException(target.toString()));
                importButton.doClick();
                assertTrue(feedback.isErrorTone());

                // Also verify direct non-existent file produces io-read error
                service.previewFailure = null;
                nextFile.set(tempDir.resolve("missing.json"));
                importButton.doClick();
                assertTrue(feedback.isErrorTone());

                final Set<String> uniqueMessages = new HashSet<>(messages);
                assertEquals(
                        messages.size(),
                        uniqueMessages.size(),
                        "each error category must produce a distinct localized message: " + messages);
                assertTrue(service.importedPayloads.isEmpty());
            } finally {
                window.close();
                dialog.dispose();
            }
        });
    }

    @Test
    void asyncSlowTransferKeepsEdtResponsiveLocksControlsAndHandlesWindowCloseSafely(@TempDir final Path tempDir)
            throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");
        final PluginLocalization i18n =
                loadLocalization("META-INF/turboism/i18n/messages_en.properties", Locale.ENGLISH);
        final StubKeybindingService service = new StubKeybindingService(SAMPLE_ROWS);
        final CountDownLatch workerStarted = new CountDownLatch(1);
        final CountDownLatch releaseWorker = new CountDownLatch(1);
        final CountDownLatch workerFinished = new CountDownLatch(1);
        service.onPreviewHook = () -> {
            workerStarted.countDown();
            try {
                releaseWorker.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            } finally {
                workerFinished.countDown();
            }
        };
        final Path validImport = tempDir.resolve("slow.json");
        Files.writeString(validImport, "{\"version\":1}", StandardCharsets.UTF_8);

        final ExecutorService serial =
                RuntimeThreads.serialLane(RuntimeThreads.daemonThreadsWithFixedName("test-keybindings-transfer"));
        final AtomicBoolean previewShown = new AtomicBoolean(false);
        final KeybindingsWindow window = new KeybindingsWindow(
                i18n,
                service,
                (owner, title) -> null,
                (owner, title, message) -> true,
                (owner, title, message) -> {},
                (owner, title, save) -> validImport,
                serial,
                (owner, preview) -> {
                    previewShown.set(true);
                    return true;
                });

        try {
            SwingUtilities.invokeAndWait(() -> {
                window.createDialog();
                window.refresh();
                final JButton importButton = (JButton) get(window, "importProfile");
                final JButton exportButton = (JButton) get(window, "exportProfile");
                final JButton resetAllButton = (JButton) get(window, "resetAll");
                final JTable table = (JTable) get(window, "table");
                final ActionFeedback feedback = (ActionFeedback) get(window, "feedback");

                importButton.doClick();

                // EDT returned immediately; controls are locked and feedback is busy
                assertTrue(window.isTransferInProgress());
                assertFalse(importButton.isEnabled());
                assertFalse(exportButton.isEnabled());
                assertFalse(resetAllButton.isEnabled());
                assertFalse(table.isEnabled());
                assertTrue(feedback.progressBar().isVisible());
                assertTrue(feedback.progressBar().isIndeterminate());
            });

            assertTrue(workerStarted.await(5, TimeUnit.SECONDS), "worker should start off the EDT");

            // Closing the window mid-transfer must not throw when the worker later completes
            window.close();
            releaseWorker.countDown();
            assertTrue(workerFinished.await(5, TimeUnit.SECONDS));
            SwingUtilities.invokeAndWait(() -> {});
            assertFalse(previewShown.get(), "closed window must not show late preview dialog");
            assertTrue(service.importedPayloads.isEmpty());
        } finally {
            releaseWorker.countDown();
            serial.shutdownNow();
        }
    }

    private static JButton findButton(final Container root, final String text) {
        for (final Component child : root.getComponents()) {
            if (child instanceof JButton button && text.equals(button.getText())) {
                return button;
            }
            if (child instanceof Container container) {
                final JButton found = findButton(container, text);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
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
        String exportedJson = "{}";
        ProfileImportPreview nextPreview = ProfileImportPreview.empty();
        RuntimeException previewFailure;
        Runnable onPreviewHook;
        final List<String> boundCalls = new ArrayList<>();
        final AtomicInteger resetAllCalls = new AtomicInteger();
        final List<String> importedPayloads = new ArrayList<>();
        final AtomicInteger activeSuspensions = new AtomicInteger();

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
        public void resetAll() {
            if (failMutations) throw new IllegalStateException("secret-internal-detail");
            resetAllCalls.incrementAndGet();
        }

        @Override
        public String exportProfileJson() {
            if (failMutations) throw new IllegalStateException("secret-internal-detail");
            return exportedJson;
        }

        @Override
        public ProfileImportPreview previewImportProfileJson(final String json) {
            if (onPreviewHook != null) onPreviewHook.run();
            if (previewFailure != null) throw previewFailure;
            if (failMutations) throw new IllegalArgumentException("secret-internal-detail");
            return nextPreview;
        }

        @Override
        public void importProfileJson(final String json) {
            if (failMutations) throw new IllegalArgumentException("secret-internal-detail");
            importedPayloads.add(json);
        }

        @Override
        public Registration suspendInterception() {
            activeSuspensions.incrementAndGet();
            final AtomicBoolean released = new AtomicBoolean();
            return () -> {
                if (released.compareAndSet(false, true)) {
                    activeSuspensions.decrementAndGet();
                }
            };
        }
    }

    @Test
    void targetedShowSelectsExactRowAndClearsConflictsOnly() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");
        final PluginLocalization i18n =
                loadLocalization("META-INF/turboism/i18n/messages_en.properties", Locale.ENGLISH);
        final StubKeybindingService service = new StubKeybindingService(SAMPLE_ROWS);
        final KeybindingsWindow window = new KeybindingsWindow(i18n, service, (owner, title) -> null);

        try {
            SwingUtilities.invokeAndWait(() -> {
                window.show();
                final JCheckBox conflictsOnly = (JCheckBox) get(window, "conflictsOnly");
                conflictsOnly.setSelected(true);
            });
            window.show("native:undo", "Undo");
            SwingUtilities.invokeAndWait(() -> {
                final JCheckBox conflictsOnly = (JCheckBox) get(window, "conflictsOnly");
                final JTextField filterField = (JTextField) get(window, "filterField");
                final JTable table = (JTable) get(window, "table");
                assertFalse(conflictsOnly.isSelected(), "targeted show must clear conflictsOnly");
                assertEquals("Undo", filterField.getText());
                assertEquals(1, table.getRowCount());
                assertEquals(0, table.getSelectedRow());
                assertEquals("Undo", table.getValueAt(0, 1));
            });
        } finally {
            window.close();
        }
    }

    @Test
    void targetedShowUnknownRowFallsBackToFilterQueryWithoutBlocking() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");
        final PluginLocalization i18n =
                loadLocalization("META-INF/turboism/i18n/messages_en.properties", Locale.ENGLISH);
        final StubKeybindingService service = new StubKeybindingService(SAMPLE_ROWS);
        final KeybindingsWindow window = new KeybindingsWindow(i18n, service, (owner, title) -> null);

        try {
            window.show("native:nonexistent", "Save");
            SwingUtilities.invokeAndWait(() -> {
                final JTextField filterField = (JTextField) get(window, "filterField");
                final JTable table = (JTable) get(window, "table");
                assertEquals("Save", filterField.getText());
                assertTrue(table.getRowCount() >= 1);
                assertEquals(0, table.getSelectedRow());
            });
        } finally {
            window.close();
        }
    }

    @Test
    void captureDialogReleasesSuspensionAndDispatcherOnCloseCancelAndEscape() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");
        final PluginLocalization i18n =
                loadLocalization("META-INF/turboism/i18n/messages_en.properties", Locale.ENGLISH);
        final StubKeybindingService service = new StubKeybindingService(SAMPLE_ROWS);
        final KeybindingsWindow window = new KeybindingsWindow(i18n, service);

        for (final String exitMode : List.of("WINDOW_CLOSING", "CANCEL_BUTTON", "ESCAPE_KEY")) {
            final AtomicReference<JDialog> recorderRef = new AtomicReference<>();
            final AtomicReference<String> capturedResult = new AtomicReference<>("UNSET");
            final String title = "Capture-" + exitMode;

            SwingUtilities.invokeAndWait(() -> {
                SwingUtilities.invokeLater(() -> {
                    final JDialog recorder = findVisibleModalDialog(title);
                    assertNotNull(recorder, "modal capture dialog should be visible for " + exitMode);
                    recorderRef.set(recorder);
                    assertEquals(WindowConstants.DISPOSE_ON_CLOSE, recorder.getDefaultCloseOperation());
                    assertEquals(1, service.activeSuspensions.get(), "suspension should be active while capturing");
                    switch (exitMode) {
                        case "WINDOW_CLOSING" ->
                            recorder.dispatchEvent(new WindowEvent(recorder, WindowEvent.WINDOW_CLOSING));
                        case "CANCEL_BUTTON" -> {
                            final JButton cancel = findButton(recorder, i18n.text("common.cancel"));
                            assertNotNull(cancel);
                            cancel.doClick();
                        }
                        case "ESCAPE_KEY" -> triggerEscape(recorder);
                        default -> throw new AssertionError(exitMode);
                    }
                });
                capturedResult.set(window.capture(null, title));
            });

            assertEquals(null, capturedResult.get(), "cancelling capture via " + exitMode + " must return null");
            assertEquals(
                    0,
                    service.activeSuspensions.get(),
                    "suspension must be released after closing capture via " + exitMode);
            final JDialog recorder = recorderRef.get();
            assertNotNull(recorder);
            assertFalse(recorder.isDisplayable(), "capture dialog must be disposed after " + exitMode);

            // Verify no leaked global KeyEventDispatcher swallows subsequent keys
            final AtomicBoolean reachedPostProcessor = new AtomicBoolean();
            final java.awt.KeyEventPostProcessor probePostProcessor = event -> {
                if (event.getKeyCode() == KeyEvent.VK_A) {
                    reachedPostProcessor.set(true);
                }
                return false;
            };
            final KeyboardFocusManager kfm = KeyboardFocusManager.getCurrentKeyboardFocusManager();
            kfm.addKeyEventPostProcessor(probePostProcessor);
            try {
                SwingUtilities.invokeAndWait(() -> {
                    final JTextField probe = new JTextField();
                    final KeyEvent key = new KeyEvent(probe, KeyEvent.KEY_PRESSED, 0L, 0, KeyEvent.VK_A, 'a');
                    kfm.dispatchKeyEvent(key);
                });
            } finally {
                kfm.removeKeyEventPostProcessor(probePostProcessor);
            }
            assertTrue(
                    reachedPostProcessor.get(),
                    "global KeyboardFocusManager must not retain capture dispatcher after " + exitMode);
        }
    }

    @Test
    void recordKeysStopsOnDeactivationFocusLossAndInactiveDispatchWithoutSwallowingOtherWindowKeys() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");
        final PluginLocalization i18n =
                loadLocalization("META-INF/turboism/i18n/messages_en.properties", Locale.ENGLISH);
        final StubKeybindingService service = new StubKeybindingService(SAMPLE_ROWS);
        final KeybindingsWindow window = new KeybindingsWindow(i18n, service, (owner, title) -> null);

        SwingUtilities.invokeAndWait(() -> {
            final JDialog dialog = window.createDialog();
            try {
                window.refresh();
                final JTextField filterField = (JTextField) get(window, "filterField");
                final JToggleButton recordKeys = (JToggleButton) get(window, "recordKeys");

                // 1. Window deactivation immediately stops Record Keys and deselects button
                recordKeys.doClick();
                assertTrue(recordKeys.isSelected());
                assertEquals(1, service.activeSuspensions.get());
                assertNotNull(window.recordSession());

                final WindowEvent deactivated = new WindowEvent(dialog, WindowEvent.WINDOW_DEACTIVATED);
                for (final WindowListener listener : dialog.getWindowListeners()) {
                    listener.windowDeactivated(deactivated);
                }
                assertFalse(recordKeys.isSelected(), "windowDeactivated must deselect recordKeys");
                assertEquals(0, service.activeSuspensions.get(), "windowDeactivated must release suspension");
                assertEquals(null, window.recordSession(), "windowDeactivated must clear recordSession");

                // 2. Window focus loss immediately stops Record Keys and deselects button
                recordKeys.doClick();
                assertTrue(recordKeys.isSelected());
                assertEquals(1, service.activeSuspensions.get());

                final WindowEvent lostFocus = new WindowEvent(dialog, WindowEvent.WINDOW_LOST_FOCUS);
                for (final WindowFocusListener listener : dialog.getWindowFocusListeners()) {
                    listener.windowLostFocus(lostFocus);
                }
                assertFalse(recordKeys.isSelected(), "windowLostFocus must deselect recordKeys");
                assertEquals(0, service.activeSuspensions.get(), "windowLostFocus must release suspension");
                assertEquals(null, window.recordSession(), "windowLostFocus must clear recordSession");

                // 3. Dispatching a key while dialog is inactive passes event through and auto-terminates session
                recordKeys.doClick();
                assertTrue(recordKeys.isSelected());
                final KeyRecordingSession session = window.recordSession();
                assertNotNull(session);
                assertFalse(dialog.isActive(), "hidden dialog must not be active");

                final JTextField externalInput = new JTextField();
                final KeyEvent externalKey = new KeyEvent(
                        externalInput, KeyEvent.KEY_PRESSED, 0L, InputEvent.CTRL_DOWN_MASK, KeyEvent.VK_S, 's');
                assertFalse(
                        session.dispatcher().dispatchKeyEvent(externalKey),
                        "inactive dialog must not swallow keys intended for another window");
                assertEquals("", filterField.getText(), "filterField must not be modified by external keys");
                assertFalse(recordKeys.isSelected(), "inactive dispatch must auto-deselect recordKeys");
                assertEquals(0, service.activeSuspensions.get(), "inactive dispatch must release suspension");
                assertEquals(null, window.recordSession(), "inactive dispatch must clear recordSession");
            } finally {
                window.close();
                dialog.dispose();
            }
        });
    }

    @Test
    void importPreviewAndAddNativeDialogsSetDisposeOnCloseAndCancelOnEscape() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");
        final PluginLocalization i18n =
                loadLocalization("META-INF/turboism/i18n/messages_en.properties", Locale.ENGLISH);
        final StubKeybindingService service = new StubKeybindingService(SAMPLE_ROWS);
        final KeybindingsWindow window = new KeybindingsWindow(i18n, service, (owner, title) -> "Ctrl+Alt+K");

        SwingUtilities.invokeAndWait(() -> {
            final JDialog owner = window.createDialog();
            try {
                // 1. Import preview dialog: DISPOSE_ON_CLOSE + Escape cancels without accepting
                final boolean[] accepted = {true};
                final ProfileImportPreview preview = new ProfileImportPreview(
                        List.of(new BindingChange(
                                Scope.PLUGIN,
                                "dev.example/run",
                                "Example Plugin: Run Action",
                                ChangeKind.MODIFIED,
                                "Ctrl+S",
                                "F6")),
                        List.of(),
                        List.of(),
                        1);
                final JDialog previewDialog = window.createImportPreviewDialog(owner, preview, accepted);
                assertNotNull(previewDialog);
                assertEquals(WindowConstants.DISPOSE_ON_CLOSE, previewDialog.getDefaultCloseOperation());
                triggerEscape(previewDialog);
                assertFalse(accepted[0], "Escape on import preview must cancel acceptance");
                assertFalse(previewDialog.isDisplayable(), "Escape on import preview must dispose dialog");

                // 2. Add Native Command dialog: DISPOSE_ON_CLOSE + Escape cancels without confirming
                final JTextField label = new JTextField("Custom Action", 22);
                final String[] captured = {"Ctrl+Alt+K"};
                final boolean[] confirmed = {true};
                final JDialog addNativeDialog = window.createAddNativeCommandDialog(owner, label, captured, confirmed);
                assertNotNull(addNativeDialog);
                assertEquals(WindowConstants.DISPOSE_ON_CLOSE, addNativeDialog.getDefaultCloseOperation());
                triggerEscape(addNativeDialog);
                assertFalse(confirmed[0], "Escape on Add Native Command dialog must cancel confirmation");
                assertFalse(addNativeDialog.isDisplayable(), "Escape on Add Native Command dialog must dispose dialog");
            } finally {
                window.close();
                owner.dispose();
            }
        });
    }

    @Test
    void importPreviewConflictBannerUsesShellThemeTokensAndUpdatesOnLookAndFeelChange() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");
        final PluginLocalization i18n =
                loadLocalization("META-INF/turboism/i18n/messages_en.properties", Locale.ENGLISH);
        final StubKeybindingService service = new StubKeybindingService(SAMPLE_ROWS);
        final KeybindingsWindow window = new KeybindingsWindow(i18n, service, (owner, title) -> null);

        final ShellThemeTokens.BadgeColors lightPalette = ShellThemeTokens.warningBanner(false);
        final ShellThemeTokens.BadgeColors darkPalette = ShellThemeTokens.warningBanner(true);
        assertFalse(lightPalette.equals(darkPalette), "light and dark warning banner palettes must differ");

        final boolean hadPanelBg = UIManager.getDefaults().containsKey("Panel.background");
        final Object previousPanelBg = hadPanelBg ? UIManager.get("Panel.background") : null;
        try {
            SwingUtilities.invokeAndWait(() -> {
                final ProfileImportPreview preview = new ProfileImportPreview(
                        List.of(new BindingChange(
                                Scope.PLUGIN,
                                "dev.example/run",
                                "Example Plugin: Run Action",
                                ChangeKind.MODIFIED,
                                "Ctrl+S",
                                "F6")),
                        List.of(),
                        List.of(),
                        2);

                // Light theme
                UIManager.put("Panel.background", new Color(0xF5F5F5));
                final JDialog previewDialog = window.createImportPreviewDialog(null, preview, new boolean[] {false});
                try {
                    final JPanel banner = findNamedPanel(previewDialog, KeybindingsWindow.CONFLICT_BANNER_NAME);
                    assertNotNull(banner, "conflict warning banner must be present");
                    final JLabel label = findFirstLabel(banner);
                    assertNotNull(label, "conflict warning banner label must be present");

                    assertEquals(lightPalette.background(), banner.getBackground());
                    assertEquals(lightPalette.foreground(), label.getForeground());

                    // Switch to Dark theme and refresh UI tree
                    UIManager.put("Panel.background", new Color(0x1E1F22));
                    SwingUtilities.updateComponentTreeUI(previewDialog);

                    assertEquals(darkPalette.background(), banner.getBackground());
                    assertEquals(darkPalette.foreground(), label.getForeground());
                } finally {
                    previewDialog.dispose();
                }
            });
        } finally {
            SwingUtilities.invokeAndWait(() -> UIManager.put("Panel.background", previousPanelBg));
        }
    }

    private static void triggerEscape(final JDialog dialog) {
        final Object actionKey = dialog.getRootPane()
                .getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                .get(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0));
        assertNotNull(actionKey, "Escape input mapping must be installed on dialog root pane");
        final Action escapeAction = dialog.getRootPane().getActionMap().get(actionKey);
        assertNotNull(escapeAction, "Escape action must be installed on dialog root pane");
        escapeAction.actionPerformed(new ActionEvent(dialog, ActionEvent.ACTION_PERFORMED, "escape"));
    }

    private static JDialog findVisibleModalDialog(final String title) {
        for (final Window window : Window.getWindows()) {
            if (window instanceof JDialog dialog && dialog.isShowing() && title.equals(dialog.getTitle())) {
                return dialog;
            }
        }
        return null;
    }

    private static JPanel findNamedPanel(final Container root, final String name) {
        for (final Component child : root.getComponents()) {
            if (child instanceof JPanel panel && name.equals(panel.getName())) {
                return panel;
            }
            if (child instanceof Container container) {
                final JPanel found = findNamedPanel(container, name);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static JLabel findFirstLabel(final Container root) {
        for (final Component child : root.getComponents()) {
            if (child instanceof JLabel label) {
                return label;
            }
            if (child instanceof Container container) {
                final JLabel found = findFirstLabel(container);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }
}
