package dev.turboism.plugin.parametersync.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.parametersync.domain.SyncMode;
import dev.turboism.plugin.parametersync.domain.SyncRuleSet;
import dev.turboism.sdk.cubism.event.ParameterValueEvent;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.Glues;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.Parameters;
import dev.turboism.sdk.cubism.model.Parts;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.Registration;
import java.awt.Component;
import java.awt.Container;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowEvent;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import javax.swing.Action;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.ListCellRenderer;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

class ParameterSyncDialogTest {

    private final PluginLocalization localization = new PluginLocalization() {
        @Override
        public Locale locale() {
            return Locale.ROOT;
        }

        @Override
        public String text(final String key) {
            return switch (key) {
                case "dialog.top.count" -> "Synchronized: %d parameter(s)";
                default -> key;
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

    @Test
    void dialogRendersAllParametersWithCheckboxes() {
        final DummyModel model = new DummyModel("m1");
        model.addParam("ParamA", -30.0f, 30.0f);
        model.addParam("ParamB", 0.0f, 1.0f);

        final SyncRuleSet ruleSet = new SyncRuleSet();
        ruleSet.setSynchronized("ParamA", true);
        ruleSet.setSynchronized("ParamB", true);

        final ParameterSyncDialog dialog = new ParameterSyncDialog(model, "ParamA", ruleSet, null, localization);

        assertEquals(2, dialog.table().getRowCount());
        assertTrue((Boolean) dialog.table().getValueAt(0, 0));
        assertTrue(((String) dialog.table().getValueAt(0, 1)).contains("ParamA"));
        assertTrue((Boolean) dialog.table().getValueAt(1, 0));
        assertTrue(((String) dialog.table().getValueAt(1, 1)).contains("ParamB"));

        assertNotNull(dialog.countLabel());
        assertTrue(dialog.countLabel().getText().contains("2"));

        dialog.dispose();
    }

    @Test
    void dialogTogglesGlobalEnabledState() {
        final DummyModel model = new DummyModel("m1");
        final SyncRuleSet ruleSet = new SyncRuleSet();
        assertTrue(ruleSet.isGlobalEnabled());

        final ParameterSyncDialog dialog = new ParameterSyncDialog(model, null, ruleSet, null, localization);

        dialog.globalEnabledCheck().doClick();
        assertFalse(ruleSet.isGlobalEnabled());

        dialog.globalEnabledCheck().doClick();
        assertTrue(ruleSet.isGlobalEnabled());

        dialog.dispose();
    }

    @Test
    void togglingCheckboxUpdatesRuleSetAndCountLabel() {
        final DummyModel model = new DummyModel("m1");
        model.addParam("ParamA", 0.0f, 1.0f);
        model.addParam("ParamB", 0.0f, 1.0f);

        final SyncRuleSet ruleSet = new SyncRuleSet();
        final ParameterSyncDialog dialog = new ParameterSyncDialog(model, null, ruleSet, null, localization);

        assertEquals(0, ruleSet.synchronizedCount());

        // Check first parameter
        dialog.table().setValueAt(true, 0, 0);
        assertTrue(ruleSet.isSynchronized("ParamA"));
        assertTrue(dialog.countLabel().getText().contains("1"));

        // Uncheck
        dialog.table().setValueAt(false, 0, 0);
        assertFalse(ruleSet.isSynchronized("ParamA"));
        assertTrue(dialog.countLabel().getText().contains("0"));

        dialog.dispose();
    }

    @Test
    void currentColumnUpdatesFromParameterValueEventsAndUnsubscribesOnDispose() throws Exception {
        final DummyModel model = new DummyModel("m1");
        model.addParam("ParamA", 0.0f, 1.0f);
        model.addParam("ParamB", 0.0f, 1.0f);
        final Parameter paramB = model.parameters().find(new ParameterId("ParamB"));

        final List<Consumer<ParameterValueEvent.On>> listeners = new CopyOnWriteArrayList<>();
        final EventBus eventBus = new EventBus() {
            @Override
            @SuppressWarnings("unchecked")
            public <E extends TurboismEvent> Registration subscribe(
                    final Class<E> eventType, final Consumer<E> handler) {
                if (eventType == ParameterValueEvent.On.class) {
                    final Consumer<ParameterValueEvent.On> typed = (Consumer<ParameterValueEvent.On>) handler;
                    listeners.add(typed);
                    return () -> listeners.remove(typed);
                }
                return () -> {};
            }

            @Override
            public void publish(final TurboismEvent event) {}
        };

        final ParameterSyncDialog dialog =
                new ParameterSyncDialog(model, null, new SyncRuleSet(), null, localization, eventBus);
        final AtomicInteger currentColUpdates = new AtomicInteger();
        dialog.table().getModel().addTableModelListener(e -> {
            if (e.getColumn() == 3 && e.getFirstRow() == 1) {
                currentColUpdates.incrementAndGet();
            }
        });

        assertEquals(1, listeners.size(), "dialog must subscribe to ParameterValueEvent.On");
        paramB.setValue(0.75f);
        for (final Consumer<ParameterValueEvent.On> listener : listeners) {
            listener.accept(new ParameterValueEvent.On(paramB, 0.0f, 0.75f));
        }
        SwingUtilities.invokeAndWait(() -> {});

        assertEquals(1, currentColUpdates.get(), "matching Current Value cell must refresh on ParameterValueEvent.On");
        assertEquals("0.75", dialog.table().getValueAt(1, 3));

        dialog.dispose();
        assertTrue(listeners.isEmpty(), "disposing dialog must close its ParameterValueEvent.On subscription");
    }

    @Test
    void reopeningDialogWhileGloballyDisabledPreservesCheckedParameters() {
        final DummyModel model = new DummyModel("m1");
        model.addParam("ParamA", 0.0f, 1.0f);
        model.addParam("ParamB", 0.0f, 1.0f);

        final SyncRuleSet ruleSet = new SyncRuleSet();
        ruleSet.setSynchronized("ParamA", true);
        ruleSet.setSynchronized("ParamB", true);
        ruleSet.setGlobalEnabled(false);

        final ParameterSyncDialog dialog = new ParameterSyncDialog(model, null, ruleSet, null, localization);

        assertFalse(dialog.globalEnabledCheck().isSelected());
        assertTrue((Boolean) dialog.table().getValueAt(0, 0));
        assertTrue((Boolean) dialog.table().getValueAt(1, 0));
        assertTrue(dialog.countLabel().getText().contains("2"));

        // Re-enable global sync via the top checkbox
        dialog.globalEnabledCheck().doClick();
        assertTrue(ruleSet.isGlobalEnabled());
        assertTrue(ruleSet.isSynchronized("ParamA"));
        assertTrue(ruleSet.isSynchronized("ParamB"));

        dialog.dispose();
    }

    @Test
    void dialogManagesNamedGroupsAndPersistsImmediately() {
        final DummyModel model = new DummyModel("m1");
        model.addParam("ParamHandL", -1.0f, 1.0f);
        model.addParam("ParamHandR", -1.0f, 1.0f);
        model.addParam("ParamAngleX", -30.0f, 30.0f);
        model.addParam("ParamBodyAngleX", -10.0f, 10.0f);

        final SyncRuleSet ruleSet = new SyncRuleSet();
        final AtomicInteger saveCalls = new AtomicInteger();
        final ParameterSyncDialog dialog =
                new ParameterSyncDialog(model, null, ruleSet, id -> saveCalls.incrementAndGet(), localization);
        try {
            // Create first named group
            final var hands = dialog.createGroup("Hands Mirror");
            assertNotNull(hands);
            assertEquals(hands.id(), dialog.selectedGroupId());
            assertEquals(1, saveCalls.get());

            dialog.table().setValueAt(true, 0, ParameterSyncDialog.COL_SYNC);
            dialog.table().setValueAt(true, 1, ParameterSyncDialog.COL_SYNC);
            dialog.table()
                    .setValueAt(
                            dev.turboism.plugin.parametersync.domain.SyncMode.NORMALIZED_INVERTED,
                            1,
                            ParameterSyncDialog.COL_MODE);

            // Create second named group and switch between them
            final var headBody = dialog.createGroup("Head Body");
            assertEquals(headBody.id(), dialog.selectedGroupId());
            assertFalse((Boolean) dialog.table().getValueAt(0, ParameterSyncDialog.COL_SYNC));

            dialog.table().setValueAt(true, 2, ParameterSyncDialog.COL_SYNC);
            dialog.table().setValueAt(true, 3, ParameterSyncDialog.COL_SYNC);

            // Rename active group
            assertTrue(dialog.renameSelectedGroup("Head-Body Link"));
            assertEquals(
                    "Head-Body Link",
                    ruleSet.findRule(headBody.id()).orElseThrow().name());

            // Toggle group enable flag independently
            assertTrue(dialog.groupEnabledCheck().isSelected());
            dialog.groupEnabledCheck().doClick();
            assertFalse(ruleSet.findRule(headBody.id()).orElseThrow().enabled());
            assertTrue(ruleSet.findRule(hands.id()).orElseThrow().enabled());

            // Switch back to Hands Mirror and verify rows restore
            assertTrue(dialog.selectGroup(hands.id()));
            assertTrue((Boolean) dialog.table().getValueAt(0, ParameterSyncDialog.COL_SYNC));
            assertTrue((Boolean) dialog.table().getValueAt(1, ParameterSyncDialog.COL_SYNC));
            assertEquals(
                    dev.turboism.plugin.parametersync.domain.SyncMode.NORMALIZED_INVERTED,
                    dialog.table().getValueAt(1, ParameterSyncDialog.COL_MODE));

            // Delete Hands Mirror -> switches to remaining group
            assertTrue(dialog.deleteSelectedGroup());
            assertEquals(1, ruleSet.ruleCount());
            assertEquals(headBody.id(), dialog.selectedGroupId());
            assertTrue(saveCalls.get() >= 6);
        } finally {
            dialog.dispose();
        }
    }

    @Test
    void ratioAndOffsetAreEditableOnlyInRatioModeAndRejectInvalidInputs() {
        final DummyModel model = new DummyModel("m1");
        model.addParam("ParamAngleX", -30.0f, 30.0f);
        model.addParam("ParamBodyAngleX", -10.0f, 10.0f);

        final SyncRuleSet ruleSet = new SyncRuleSet();
        final AtomicInteger saveCalls = new AtomicInteger();
        final ParameterSyncDialog dialog =
                new ParameterSyncDialog(model, null, ruleSet, id -> saveCalls.incrementAndGet(), localization);
        try {
            final var tableModel = dialog.table().getModel();
            // Unchecked row: mode, ratio, offset are not editable
            assertFalse(tableModel.isCellEditable(1, ParameterSyncDialog.COL_MODE));
            assertFalse(tableModel.isCellEditable(1, ParameterSyncDialog.COL_RATIO));
            assertFalse(tableModel.isCellEditable(1, ParameterSyncDialog.COL_OFFSET));

            // Check row -> mode becomes editable, ratio/offset still locked in NORMALIZED_RANGE
            dialog.table().setValueAt(true, 1, ParameterSyncDialog.COL_SYNC);
            assertTrue(tableModel.isCellEditable(1, ParameterSyncDialog.COL_MODE));
            assertFalse(tableModel.isCellEditable(1, ParameterSyncDialog.COL_RATIO));
            assertFalse(tableModel.isCellEditable(1, ParameterSyncDialog.COL_OFFSET));

            // Switch to RATIO mode -> ratio and offset become editable
            dialog.table()
                    .setValueAt(
                            dev.turboism.plugin.parametersync.domain.SyncMode.RATIO, 1, ParameterSyncDialog.COL_MODE);
            assertTrue(tableModel.isCellEditable(1, ParameterSyncDialog.COL_RATIO));
            assertTrue(tableModel.isCellEditable(1, ParameterSyncDialog.COL_OFFSET));

            // Valid ratio & offset persist
            dialog.table().setValueAt("0.5", 1, ParameterSyncDialog.COL_RATIO);
            dialog.table().setValueAt("-1.25", 1, ParameterSyncDialog.COL_OFFSET);
            final var member = ruleSet.findRule(dialog.selectedGroupId())
                    .orElseThrow()
                    .member("ParamBodyAngleX")
                    .orElseThrow();
            assertEquals(0.5f, member.ratio(), 1e-4f);
            assertEquals(-1.25f, member.offset(), 1e-4f);

            // Invalid / non-finite values revert to previous valid values without saving
            final int savesBeforeInvalid = saveCalls.get();
            dialog.table().setValueAt("not-a-number", 1, ParameterSyncDialog.COL_RATIO);
            dialog.table().setValueAt("NaN", 1, ParameterSyncDialog.COL_OFFSET);
            dialog.table().setValueAt("Infinity", 1, ParameterSyncDialog.COL_RATIO);
            assertEquals(savesBeforeInvalid, saveCalls.get());
            final var afterInvalid = ruleSet.findRule(dialog.selectedGroupId())
                    .orElseThrow()
                    .member("ParamBodyAngleX")
                    .orElseThrow();
            assertEquals(0.5f, afterInvalid.ratio(), 1e-4f);
            assertEquals(-1.25f, afterInvalid.offset(), 1e-4f);
        } finally {
            dialog.dispose();
        }
    }

    @Test
    void clearButtonDisabledWhenEmptyAndRequiresConfirmationWhenPopulated() throws Exception {
        final DummyModel model = new DummyModel("m1");
        model.addParam("ParamA", 0.0f, 1.0f);
        model.addParam("ParamB", 0.0f, 1.0f);

        final SyncRuleSet ruleSet = new SyncRuleSet();
        final AtomicInteger saveCalls = new AtomicInteger();
        final PluginLocalization realI18n = loadBundleLocalization("messages.properties");
        final ParameterSyncDialog dialog =
                new ParameterSyncDialog(model, null, ruleSet, id -> saveCalls.incrementAndGet(), realI18n);
        try {
            assertFalse(
                    dialog.clearSelectionButton().isEnabled(),
                    "clear button must be disabled when 0 parameters are checked");

            dialog.createGroup("Hands");
            assertFalse(dialog.clearSelectionButton().isEnabled());

            dialog.table().setValueAt(true, 0, ParameterSyncDialog.COL_SYNC);
            dialog.table().setValueAt(true, 1, ParameterSyncDialog.COL_SYNC);
            assertTrue(dialog.clearSelectionButton().isEnabled());

            final int savesBeforeCancel = saveCalls.get();
            final AtomicReference<String> cancelMessage = new AtomicReference<>();
            // 1. Click Clear -> Cancel: nothing cleared, no save
            invokeModalTrigger(
                    () -> dialog.clearSelectionButton().doClick(),
                    ParameterSyncPromptDialogs.CONFIRM_DIALOG_NAME,
                    confirmDialog -> {
                        final JTextArea msg = findNamed(
                                confirmDialog, ParameterSyncPromptDialogs.CONFIRM_MESSAGE_NAME, JTextArea.class);
                        assertNotNull(msg);
                        cancelMessage.set(msg.getText());
                        final JButton cancel = findNamed(
                                confirmDialog, ParameterSyncPromptDialogs.CONFIRM_CANCEL_BUTTON_NAME, JButton.class);
                        assertNotNull(cancel);
                        cancel.doClick();
                    });
            assertTrue(cancelMessage.get().contains("Hands"));
            assertTrue(cancelMessage.get().contains("2"));
            assertEquals(2, ruleSet.synchronizedCount());
            assertEquals(savesBeforeCancel, saveCalls.get());

            // 2. Click Clear -> Escape: nothing cleared, no save
            invokeModalTrigger(
                    () -> dialog.clearSelectionButton().doClick(),
                    ParameterSyncPromptDialogs.CONFIRM_DIALOG_NAME,
                    this::triggerEscape);
            assertEquals(2, ruleSet.synchronizedCount());
            assertEquals(savesBeforeCancel, saveCalls.get());

            // 3. Click Clear -> Confirm: clears members, disables button, persists once
            invokeModalTrigger(
                    () -> dialog.clearSelectionButton().doClick(),
                    ParameterSyncPromptDialogs.CONFIRM_DIALOG_NAME,
                    confirmDialog -> {
                        final JButton ok = findNamed(
                                confirmDialog, ParameterSyncPromptDialogs.CONFIRM_OK_BUTTON_NAME, JButton.class);
                        assertNotNull(ok);
                        ok.doClick();
                    });
            assertEquals(0, ruleSet.synchronizedCount());
            assertEquals(savesBeforeCancel + 1, saveCalls.get());
            assertFalse(dialog.clearSelectionButton().isEnabled());
        } finally {
            dialog.dispose();
        }
    }

    @Test
    void deleteGroupButtonRequiresConfirmationAndRespectsCancelEscapeAndConfirm() throws Exception {
        final DummyModel model = new DummyModel("m1");
        model.addParam("ParamA", 0.0f, 1.0f);
        model.addParam("ParamB", 0.0f, 1.0f);

        final SyncRuleSet ruleSet = new SyncRuleSet();
        final AtomicInteger saveCalls = new AtomicInteger();
        final PluginLocalization realI18n = loadBundleLocalization("messages.properties");
        final ParameterSyncDialog dialog =
                new ParameterSyncDialog(model, null, ruleSet, id -> saveCalls.incrementAndGet(), realI18n);
        try {
            dialog.createGroup("Eyes Sync");
            dialog.table().setValueAt(true, 0, ParameterSyncDialog.COL_SYNC);
            dialog.table().setValueAt(true, 1, ParameterSyncDialog.COL_SYNC);

            final int savesBefore = saveCalls.get();
            final AtomicReference<String> dialogMessage = new AtomicReference<>();

            // 1. Cancel keeps group intact
            invokeModalTrigger(
                    () -> dialog.deleteGroupButton().doClick(),
                    ParameterSyncPromptDialogs.CONFIRM_DIALOG_NAME,
                    confirmDialog -> {
                        final JTextArea msg = findNamed(
                                confirmDialog, ParameterSyncPromptDialogs.CONFIRM_MESSAGE_NAME, JTextArea.class);
                        assertNotNull(msg);
                        dialogMessage.set(msg.getText());
                        final JButton cancel = findNamed(
                                confirmDialog, ParameterSyncPromptDialogs.CONFIRM_CANCEL_BUTTON_NAME, JButton.class);
                        assertNotNull(cancel);
                        cancel.doClick();
                    });
            assertTrue(dialogMessage.get().contains("Eyes Sync"));
            assertTrue(dialogMessage.get().contains("2"));
            assertEquals(1, ruleSet.ruleCount());
            assertEquals(savesBefore, saveCalls.get());

            // 2. Escape keeps group intact
            invokeModalTrigger(
                    () -> dialog.deleteGroupButton().doClick(),
                    ParameterSyncPromptDialogs.CONFIRM_DIALOG_NAME,
                    this::triggerEscape);
            assertEquals(1, ruleSet.ruleCount());
            assertEquals(savesBefore, saveCalls.get());

            // 3. Confirm deletes group and persists
            invokeModalTrigger(
                    () -> dialog.deleteGroupButton().doClick(),
                    ParameterSyncPromptDialogs.CONFIRM_DIALOG_NAME,
                    confirmDialog -> {
                        final JButton ok = findNamed(
                                confirmDialog, ParameterSyncPromptDialogs.CONFIRM_OK_BUTTON_NAME, JButton.class);
                        assertNotNull(ok);
                        ok.doClick();
                    });
            assertEquals(0, ruleSet.ruleCount());
            assertEquals(savesBefore + 1, saveCalls.get());
        } finally {
            dialog.dispose();
        }
    }

    @Test
    void themedInputDialogSupportsPrefillBlankValidationEnterAndEscapeForCreateAndRename() throws Exception {
        final DummyModel model = new DummyModel("m1");
        model.addParam("ParamA", 0.0f, 1.0f);

        final SyncRuleSet ruleSet = new SyncRuleSet();
        final AtomicInteger saveCalls = new AtomicInteger();
        final PluginLocalization realI18n = loadBundleLocalization("messages.properties");
        final ParameterSyncDialog dialog =
                new ParameterSyncDialog(model, null, ruleSet, id -> saveCalls.incrementAndGet(), realI18n);
        try {
            // 1. New group: prefilled suggestion, blank rejected with inline error, then Enter submits
            invokeModalTrigger(
                    () -> dialog.newGroupButton().doClick(),
                    ParameterSyncPromptDialogs.INPUT_DIALOG_NAME,
                    inputDialog -> {
                        final JTextField field =
                                findNamed(inputDialog, ParameterSyncPromptDialogs.INPUT_FIELD_NAME, JTextField.class);
                        final JLabel error =
                                findNamed(inputDialog, ParameterSyncPromptDialogs.INPUT_ERROR_NAME, JLabel.class);
                        final JButton ok =
                                findNamed(inputDialog, ParameterSyncPromptDialogs.INPUT_OK_BUTTON_NAME, JButton.class);
                        assertNotNull(field);
                        assertNotNull(error);
                        assertNotNull(ok);
                        assertTrue(field.getText().contains("Default 1"));
                        assertFalse(error.isVisible());

                        // Blank submission shows inline error and keeps dialog open
                        field.setText("   ");
                        ok.doClick();
                        assertTrue(error.isVisible());
                        assertTrue(inputDialog.isShowing());

                        // Typing valid name clears inline error and Enter submits
                        field.setText("Brows Sync");
                        assertFalse(error.isVisible());
                        field.postActionEvent();
                    });
            assertEquals(1, ruleSet.ruleCount());
            assertEquals("Brows Sync", ruleSet.allRules().get(0).name());

            // 2. Rename group: Escape cancels without changing name or saving
            final int savesBeforeRenameCancel = saveCalls.get();
            invokeModalTrigger(
                    () -> dialog.renameGroupButton().doClick(),
                    ParameterSyncPromptDialogs.INPUT_DIALOG_NAME,
                    inputDialog -> {
                        final JTextField field =
                                findNamed(inputDialog, ParameterSyncPromptDialogs.INPUT_FIELD_NAME, JTextField.class);
                        assertNotNull(field);
                        assertEquals("Brows Sync", field.getText());
                        field.setText("Should Not Apply");
                        triggerEscape(inputDialog);
                    });
            assertEquals("Brows Sync", ruleSet.allRules().get(0).name());
            assertEquals(savesBeforeRenameCancel, saveCalls.get());

            // 3. Rename group: Confirm applies new name
            invokeModalTrigger(
                    () -> dialog.renameGroupButton().doClick(),
                    ParameterSyncPromptDialogs.INPUT_DIALOG_NAME,
                    inputDialog -> {
                        final JTextField field =
                                findNamed(inputDialog, ParameterSyncPromptDialogs.INPUT_FIELD_NAME, JTextField.class);
                        final JButton ok =
                                findNamed(inputDialog, ParameterSyncPromptDialogs.INPUT_OK_BUTTON_NAME, JButton.class);
                        assertNotNull(field);
                        assertNotNull(ok);
                        field.setText("Eyebrows Mirror");
                        ok.doClick();
                    });
            assertEquals("Eyebrows Mirror", ruleSet.allRules().get(0).name());
            assertEquals(savesBeforeRenameCancel + 1, saveCalls.get());
        } finally {
            dialog.dispose();
        }
    }

    @Test
    void activeRatioAndOffsetCellEditsCommitOnWindowClosingAndDispose() {
        final DummyModel model = new DummyModel("m1");
        model.addParam("ParamAngleX", -30.0f, 30.0f);

        final SyncRuleSet ruleSet = new SyncRuleSet();
        final AtomicInteger saveCalls = new AtomicInteger();
        final ParameterSyncDialog dialog =
                new ParameterSyncDialog(model, null, ruleSet, id -> saveCalls.incrementAndGet(), localization);
        try {
            assertEquals(Boolean.TRUE, dialog.table().getClientProperty("terminateEditOnFocusLost"));

            dialog.table().setValueAt(true, 0, ParameterSyncDialog.COL_SYNC);
            dialog.table().setValueAt(SyncMode.RATIO, 0, ParameterSyncDialog.COL_MODE);

            // Begin editing ratio without pressing Enter, then fire windowClosing
            assertTrue(dialog.table().editCellAt(0, ParameterSyncDialog.COL_RATIO));
            final Component ratioEditor = dialog.table().getEditorComponent();
            assertTrue(ratioEditor instanceof JTextField);
            ((JTextField) ratioEditor).setText("2.25");
            assertTrue(dialog.table().isEditing());

            final int savesBeforeClosing = saveCalls.get();
            dialog.dispatchEvent(new WindowEvent(dialog, WindowEvent.WINDOW_CLOSING));
            assertFalse(dialog.table().isEditing());
            assertEquals(savesBeforeClosing + 1, saveCalls.get());
            assertEquals(
                    2.25f,
                    ruleSet.findRule(dialog.selectedGroupId())
                            .orElseThrow()
                            .member("ParamAngleX")
                            .orElseThrow()
                            .ratio(),
                    1e-4f);

            // Begin editing offset without pressing Enter, then call dispose()
            assertTrue(dialog.table().editCellAt(0, ParameterSyncDialog.COL_OFFSET));
            final Component offsetEditor = dialog.table().getEditorComponent();
            assertTrue(offsetEditor instanceof JTextField);
            ((JTextField) offsetEditor).setText("-3.5");
            assertTrue(dialog.table().isEditing());

            final int savesBeforeDispose = saveCalls.get();
            dialog.dispose();
            assertFalse(dialog.table().isEditing());
            assertEquals(savesBeforeDispose + 1, saveCalls.get());
            assertEquals(
                    -3.5f,
                    ruleSet.findRule(dialog.selectedGroupId())
                            .orElseThrow()
                            .member("ParamAngleX")
                            .orElseThrow()
                            .offset(),
                    1e-4f);
        } finally {
            dialog.dispose();
        }
    }

    @Test
    void invalidRatioAndOffsetShowInlineErrorBannerAndClearOnEvents() {
        final DummyModel model = new DummyModel("m1");
        model.addParam("ParamAngleX", -30.0f, 30.0f);
        model.addParam("ParamBodyAngleX", -10.0f, 10.0f);

        final SyncRuleSet ruleSet = new SyncRuleSet();
        final PluginLocalization realI18n = loadBundleLocalization("messages.properties");
        final ParameterSyncDialog dialog = new ParameterSyncDialog(model, null, ruleSet, null, realI18n);
        try {
            assertFalse(dialog.validationBanner().isVisible(), "banner must be hidden by default");
            assertEquals(760, dialog.getMinimumSize().width);
            assertEquals(440, dialog.getMinimumSize().height);

            final var group1 = dialog.createGroup("Group 1");
            final var group2 = dialog.createGroup("Group 2");
            dialog.selectGroup(group1.id());

            dialog.table().setValueAt(true, 0, ParameterSyncDialog.COL_SYNC);
            dialog.table().setValueAt(SyncMode.RATIO, 0, ParameterSyncDialog.COL_MODE);

            // Non-numeric input -> banner visible with column name and param name
            dialog.table().setValueAt("abc", 0, ParameterSyncDialog.COL_RATIO);
            assertTrue(dialog.validationBanner().isVisible());
            assertTrue(dialog.validationMessageLabel().getText().contains("Ratio"));
            assertTrue(dialog.validationMessageLabel().getText().contains("ParamAngleX"));

            // Next valid edit hides banner
            dialog.table().setValueAt("1.5", 0, ParameterSyncDialog.COL_RATIO);
            assertFalse(dialog.validationBanner().isVisible());

            // Empty string on offset -> banner visible
            dialog.table().setValueAt("  ", 0, ParameterSyncDialog.COL_OFFSET);
            assertTrue(dialog.validationBanner().isVisible());
            assertTrue(dialog.validationMessageLabel().getText().contains("Offset"));

            // Switching sync group hides banner
            dialog.selectGroup(group2.id());
            assertFalse(dialog.validationBanner().isVisible());

            // NaN -> banner visible, then changing filter hides banner
            dialog.selectGroup(group1.id());
            dialog.table().setValueAt("NaN", 0, ParameterSyncDialog.COL_RATIO);
            assertTrue(dialog.validationBanner().isVisible());
            dialog.searchField().setText("Angle");
            assertFalse(dialog.validationBanner().isVisible());

            // Infinity -> banner visible, then clicking dismiss hides banner
            dialog.table().setValueAt("Infinity", 0, ParameterSyncDialog.COL_OFFSET);
            assertTrue(dialog.validationBanner().isVisible());
            dialog.dismissValidationButton().doClick();
            assertFalse(dialog.validationBanner().isVisible());
        } finally {
            dialog.dispose();
        }
    }

    @Test
    void escapeCancelsCellEditingFirstAndOtherwiseDisposesAndUnsubscribes() throws Exception {
        final DummyModel model = new DummyModel("m1");
        model.addParam("ParamAngleX", -30.0f, 30.0f);

        final List<Consumer<ParameterValueEvent.On>> listeners = new CopyOnWriteArrayList<>();
        final EventBus eventBus = new EventBus() {
            @Override
            @SuppressWarnings("unchecked")
            public <E extends TurboismEvent> Registration subscribe(
                    final Class<E> eventType, final Consumer<E> handler) {
                if (eventType == ParameterValueEvent.On.class) {
                    final Consumer<ParameterValueEvent.On> typed = (Consumer<ParameterValueEvent.On>) handler;
                    listeners.add(typed);
                    return () -> listeners.remove(typed);
                }
                return () -> {};
            }

            @Override
            public void publish(final TurboismEvent event) {}
        };

        final SyncRuleSet ruleSet = new SyncRuleSet();
        final AtomicBoolean disposed = new AtomicBoolean(false);
        SwingUtilities.invokeAndWait(() -> {
            final ParameterSyncDialog dialog =
                    new ParameterSyncDialog(model, null, ruleSet, null, localization, eventBus) {
                        @Override
                        public void dispose() {
                            disposed.set(true);
                            super.dispose();
                        }
                    };
            try {
                dialog.table().setValueAt(true, 0, ParameterSyncDialog.COL_SYNC);
                dialog.table().setValueAt(SyncMode.RATIO, 0, ParameterSyncDialog.COL_MODE);

                assertTrue(dialog.table().editCellAt(0, ParameterSyncDialog.COL_RATIO));
                final Component editor = dialog.table().getEditorComponent();
                assertTrue(editor instanceof JTextField);
                ((JTextField) editor).setText("9.99");
                assertTrue(dialog.table().isEditing());

                // First Escape while editing: cancels cell edit only, does NOT dispose or change value
                triggerEscape(dialog);
                assertFalse(dialog.table().isEditing());
                assertFalse(disposed.get(), "Escape during cell editing must not dispose dialog");
                assertEquals(1, listeners.size(), "subscription must remain active while dialog is open");
                assertEquals(
                        1.0f,
                        ruleSet.findRule(dialog.selectedGroupId())
                                .orElseThrow()
                                .member("ParamAngleX")
                                .orElseThrow()
                                .ratio(),
                        1e-4f);

                // Second Escape when not editing: disposes dialog and releases subscription
                triggerEscape(dialog);
                assertTrue(disposed.get(), "Escape when not editing must dispose dialog");
                assertTrue(listeners.isEmpty(), "Escape dispose must close ParameterValueEvent.On subscription");
            } finally {
                dialog.dispose();
            }
        });
    }

    @Test
    void disabledGroupUsesLocalizedStatusLabelWithoutHardcodedOff() {
        final DummyModel model = new DummyModel("m1");
        model.addParam("ParamA", 0.0f, 1.0f);

        final SyncRuleSet ruleSet = new SyncRuleSet();
        final var group = ruleSet.createRule("Mirror");
        ruleSet.setRuleEnabled(group.id(), false);

        final PluginLocalization zhHans = loadBundleLocalization("messages_zh_Hans.properties");
        final ParameterSyncDialog dialog = new ParameterSyncDialog(model, null, ruleSet, null, zhHans);
        try {
            @SuppressWarnings("unchecked")
            final ListCellRenderer<Object> renderer =
                    (ListCellRenderer<Object>) dialog.groupSelector().getRenderer();
            final Component rendered = renderer.getListCellRendererComponent(
                    new JList<>(), dialog.groupSelector().getSelectedItem(), 0, false, false);
            assertTrue(rendered instanceof JLabel);
            final String text = ((JLabel) rendered).getText();
            assertTrue(text.contains("[已停用]"), "disabled group should show localized status tag, got: " + text);
            assertFalse(text.contains("[OFF]"), "disabled group must not show hardcoded [OFF], got: " + text);
        } finally {
            dialog.dispose();
        }
    }

    @Test
    void allI18nBundlesMatchBaselineKeysAndHaveNonBlankValues() throws Exception {
        final Set<String> baselineKeys = new TreeSet<>();
        try (InputStream in =
                        getClass().getClassLoader().getResourceAsStream("META-INF/turboism/i18n/baseline-keys.txt");
                BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            assertNotNull(in, "baseline-keys.txt must exist on classpath");
            String line;
            while ((line = reader.readLine()) != null) {
                final String trimmed = line.trim();
                if (!trimmed.isEmpty() && !trimmed.startsWith("#")) {
                    baselineKeys.add(trimmed);
                }
            }
        }
        assertFalse(baselineKeys.isEmpty());

        final List<String> bundles = List.of(
                "messages.properties",
                "messages_en.properties",
                "messages_ja.properties",
                "messages_ko.properties",
                "messages_zh_Hans.properties",
                "messages_zh_Hant.properties");
        for (final String bundle : bundles) {
            final Properties props = loadProperties("META-INF/turboism/i18n/" + bundle);
            final Set<String> keys = new TreeSet<>(props.stringPropertyNames());
            assertEquals(baselineKeys, keys, "Key set mismatch in " + bundle);
            for (final String key : keys) {
                final String value = props.getProperty(key);
                assertNotNull(value, key + " missing in " + bundle);
                assertFalse(value.isBlank(), key + " is blank in " + bundle);
            }
        }
    }

    private void triggerEscape(final JDialog dialog) {
        final KeyStroke escape = KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0);
        final Object actionKey = dialog.getRootPane()
                .getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                .get(escape);
        assertNotNull(actionKey, "Escape key must be bound on rootPane");
        final Action action = dialog.getRootPane().getActionMap().get(actionKey);
        assertNotNull(action, "Escape action must exist in rootPane ActionMap");
        action.actionPerformed(new ActionEvent(dialog.getRootPane(), ActionEvent.ACTION_PERFORMED, "escape"));
    }

    private void invokeModalTrigger(
            final Runnable triggerOnEdt, final String expectedDialogName, final Consumer<JDialog> interactOnEdt)
            throws Exception {
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread waiter = new Thread(() -> {
            final long deadline = System.currentTimeMillis() + 5_000L;
            while (System.currentTimeMillis() < deadline) {
                final AtomicReference<JDialog> found = new AtomicReference<>();
                try {
                    SwingUtilities.invokeAndWait(() -> {
                        for (final Window window : Window.getWindows()) {
                            if (window instanceof JDialog jd
                                    && jd.isShowing()
                                    && expectedDialogName.equals(jd.getName())) {
                                found.set(jd);
                                break;
                            }
                        }
                    });
                } catch (Exception e) {
                    failure.set(e);
                    return;
                }
                if (found.get() != null) {
                    try {
                        SwingUtilities.invokeAndWait(() -> interactOnEdt.accept(found.get()));
                    } catch (Throwable t) {
                        failure.set(t);
                    }
                    return;
                }
                Thread.yield();
            }
            failure.set(new AssertionError("Timed out waiting for modal dialog: " + expectedDialogName));
        });
        waiter.setDaemon(true);
        waiter.start();
        SwingUtilities.invokeAndWait(triggerOnEdt);
        waiter.join(6_000L);
        if (failure.get() != null) {
            throw new AssertionError("Modal dialog interaction failed", failure.get());
        }
    }

    private static <T extends Component> T findNamed(final Container root, final String name, final Class<T> type) {
        if (type.isInstance(root) && name.equals(root.getName())) {
            return type.cast(root);
        }
        for (final Component child : root.getComponents()) {
            if (type.isInstance(child) && name.equals(child.getName())) {
                return type.cast(child);
            }
            if (child instanceof Container container) {
                final T nested = findNamed(container, name, type);
                if (nested != null) {
                    return nested;
                }
            }
        }
        return null;
    }

    private static Properties loadProperties(final String resourcePath) {
        final Properties props = new Properties();
        try (InputStream in = ParameterSyncDialogTest.class.getClassLoader().getResourceAsStream(resourcePath)) {
            assertNotNull(in, "Missing resource: " + resourcePath);
            try (InputStreamReader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
                props.load(reader);
            }
            return props;
        } catch (Exception e) {
            throw new AssertionError("Failed to load " + resourcePath, e);
        }
    }

    private static PluginLocalization loadBundleLocalization(final String fileName) {
        final Properties props = loadProperties("META-INF/turboism/i18n/" + fileName);
        return new PluginLocalization() {
            @Override
            public Locale locale() {
                return Locale.ROOT;
            }

            @Override
            public String text(final String key) {
                return props.getProperty(key, key);
            }

            @Override
            public String format(final String key, final Object... arguments) {
                return String.format(Locale.ROOT, text(key), arguments);
            }

            @Override
            public boolean contains(final String key) {
                return props.containsKey(key);
            }
        };
    }

    private static final class DummyModel implements CubismModel {
        private final String guid;
        private final Map<String, DummyParameter> params = new LinkedHashMap<>();

        DummyModel(final String guid) {
            this.guid = guid;
        }

        void addParam(final String id, final float min, final float max) {
            params.put(id, new DummyParameter(id, min, max));
        }

        @Override
        public ModelId id() {
            return new ModelId(guid);
        }

        @Override
        public String name() {
            return "DummyModel";
        }

        @Override
        public Parameters parameters() {
            return new Parameters() {
                @Override
                public List<Parameter> all() {
                    return new ArrayList<>(params.values());
                }

                @Override
                public Parameter find(final ParameterId id) {
                    final DummyParameter p = params.get(id.value());
                    if (p == null) throw new NoSuchElementException(id.value());
                    return p;
                }

                @Override
                public Optional<Parameter> findById(final ParameterId id) {
                    return Optional.ofNullable(params.get(id.value()));
                }

                @Override
                public Optional<Parameter> findById(final String id) {
                    return Optional.ofNullable(params.get(id));
                }
            };
        }

        @Override
        public Parts parts() {
            return null;
        }

        @Override
        public Drawables drawables() {
            return null;
        }

        @Override
        public Deformers deformers() {
            return null;
        }

        @Override
        public Glues glues() {
            return null;
        }

        @Override
        public void update() {}
    }

    private static final class DummyParameter implements Parameter {
        private final String id;
        private final float min;
        private final float max;
        private float value;

        DummyParameter(final String id, final float min, final float max) {
            this.id = id;
            this.min = min;
            this.max = max;
            this.value = min;
        }

        @Override
        public ParameterId id() {
            return new ParameterId(id);
        }

        @Override
        public float getValue() {
            return value;
        }

        @Override
        public void setValue(final float value) {
            this.value = value;
        }

        @Override
        public float getMinimumValue() {
            return min;
        }

        @Override
        public float getMaximumValue() {
            return max;
        }

        @Override
        public float getDefaultValue() {
            return min;
        }
    }
}
