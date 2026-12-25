package dev.turboism.shell;

import dev.turboism.internal.core.KeybindingService;
import dev.turboism.keybinding.KeyStrokeCodec;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.KeyboardFocusManager;
import java.awt.Window;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiFunction;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.RowFilter;
import javax.swing.SwingUtilities;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.TableRowSorter;

/**
 * The core shell's shortcut editor: one window hosting a table of every bindable row —
 * plugin actions (including the core shell's own) and native-command translations. Every
 * mutation goes through {@link KeybindingService}; this class holds no binding state.
 *
 * <p>Capturing a keystroke installs a temporary {@link java.awt.KeyEventDispatcher} while
 * the global interceptor is suspended via {@link KeybindingService#suspendInterception()},
 * so the recorded keys never trigger a binding themselves.</p>
 */
final class KeybindingsWindow implements AutoCloseable {

    @FunctionalInterface
    interface ConfirmPrompt {
        boolean confirm(Window owner, String title, String message);
    }

    @FunctionalInterface
    interface MessagePrompt {
        void show(Window owner, String title, String message);
    }

    @FunctionalInterface
    interface FilePrompt {
        Path choose(Window owner, String title, boolean save);
    }

    private final PluginLocalization i18n;
    private final KeybindingService keybindings;
    private final BiFunction<Window, String, String> capturer;
    private final ConfirmPrompt confirmer;
    private final MessagePrompt messenger;
    private final FilePrompt fileChooser;
    private JDialog dialog;
    private Model model;
    private JTable table;
    private TableRowSorter<Model> sorter;
    private JTextField filterField;
    private JToggleButton recordKeys;
    private JCheckBox conflictsOnly;
    private TableEmptyState tableEmptyState;
    private ActionFeedback feedback;
    private JButton bind;
    private JButton clear;
    private JButton disable;
    private JButton remove;
    private JButton resetAll;
    private JButton importProfile;
    private JButton exportProfile;
    private Registration recordSuspension;
    private java.awt.KeyEventDispatcher recordDispatcher;
    private String recordedStroke;
    private boolean updatingFilterFromRecorder;

    KeybindingsWindow(final PluginLocalization i18n, final KeybindingService keybindings) {
        this(i18n, keybindings, null, null, null, null);
    }

    KeybindingsWindow(
            final PluginLocalization i18n,
            final KeybindingService keybindings,
            final BiFunction<Window, String, String> capturer) {
        this(i18n, keybindings, capturer, null, null, null);
    }

    KeybindingsWindow(
            final PluginLocalization i18n,
            final KeybindingService keybindings,
            final BiFunction<Window, String, String> capturer,
            final ConfirmPrompt confirmer,
            final MessagePrompt messenger,
            final FilePrompt fileChooser) {
        this.i18n = Objects.requireNonNull(i18n, "i18n");
        this.keybindings = Objects.requireNonNull(keybindings, "keybindings");
        this.capturer = capturer != null ? capturer : this::capture;
        this.confirmer = confirmer != null ? confirmer : CoreDialogs::confirm;
        this.messenger = messenger != null ? messenger : CoreDialogs::message;
        this.fileChooser = fileChooser != null ? fileChooser : this::chooseProfileFile;
    }

    void show() {
        CoreDialogs.onEdt(() -> {
            if (dialog == null) dialog = createDialog();
            if (feedback != null) feedback.showIdle(text("keybindings.table.hint"));
            refresh();
            CoreDialogs.show(dialog);
        });
    }

    @Override
    public void close() {
        CoreDialogs.onEdt(() -> {
            stopRecordKeys();
            if (dialog != null) dialog.dispose();
            dialog = null;
            model = null;
            table = null;
            sorter = null;
            filterField = null;
            recordKeys = null;
            conflictsOnly = null;
            tableEmptyState = null;
            feedback = null;
            bind = null;
            clear = null;
            disable = null;
            remove = null;
            resetAll = null;
            importProfile = null;
            exportProfile = null;
            recordedStroke = null;
        });
    }

    JDialog createDialog() {
        final JDialog value = CoreDialogs.create(text("window.keybindings.title"), 960, 540);
        value.setLayout(new BorderLayout(8, 8));
        value.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentHidden(final ComponentEvent event) {
                stopRecordKeys();
            }
        });
        value.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(final WindowEvent event) {
                stopRecordKeys();
            }

            @Override
            public void windowClosed(final WindowEvent event) {
                stopRecordKeys();
            }
        });

        model = new Model();
        table = new JTable(model) {
            @Override
            public String getToolTipText(final MouseEvent event) {
                final int viewRow = rowAtPoint(event.getPoint());
                if (viewRow < 0) return text("keybindings.table.hint");
                final int modelIndex = convertRowIndexToModel(viewRow);
                final KeybindingService.Row row = model.row(modelIndex);
                final List<String> colliding = model.collidingCommands(modelIndex);
                final String conflictTip;
                if (!colliding.isEmpty()) {
                    final String names = String.join(", ", colliding);
                    conflictTip = row.conflict()
                            ? i18n.format("keybindings.row.conflict.with.tooltip", names)
                            : i18n.format("keybindings.row.conflict.winner.tooltip", names);
                } else if (row.conflict()) {
                    conflictTip = text("keybindings.row.conflict.tooltip");
                } else {
                    conflictTip = null;
                }
                if (row.scope() == KeybindingService.Scope.NATIVE) {
                    final String nativeTip = i18n.format("keybindings.row.native-key.tooltip", row.nativeStroke());
                    return conflictTip != null ? nativeTip + " — " + conflictTip : nativeTip;
                }
                if (conflictTip != null) return conflictTip;
                return text("keybindings.table.hint");
            }
        };
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.getColumnModel().getColumn(0).setPreferredWidth(110);
        table.getColumnModel().getColumn(1).setPreferredWidth(260);
        table.getColumnModel().getColumn(2).setPreferredWidth(130);
        table.getColumnModel().getColumn(3).setPreferredWidth(240);
        sorter = new TableRowSorter<>(model);
        table.setRowSorter(sorter);
        table.getSelectionModel().addListSelectionListener(ignored -> updateButtons());
        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(final MouseEvent event) {
                if (!SwingUtilities.isLeftMouseButton(event) || event.getClickCount() != 2) return;
                final int viewRow = table.rowAtPoint(event.getPoint());
                if (viewRow < 0) return;
                table.setRowSelectionInterval(viewRow, viewRow);
                bindSelected();
            }
        });

        final JTextField filter = new JTextField(18);
        filterField = filter;
        filter.setToolTipText(text("keybindings.filter.tooltip"));
        filter.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            @Override
            public void insertUpdate(final javax.swing.event.DocumentEvent event) {
                onFilterTextChanged();
            }

            @Override
            public void removeUpdate(final javax.swing.event.DocumentEvent event) {
                onFilterTextChanged();
            }

            @Override
            public void changedUpdate(final javax.swing.event.DocumentEvent event) {
                onFilterTextChanged();
            }
        });

        recordKeys = new JToggleButton(text("keybindings.record-keys"));
        recordKeys.setToolTipText(text("keybindings.record-keys.tooltip"));
        recordKeys.addActionListener(ignored -> toggleRecordKeys());

        conflictsOnly = new JCheckBox(text("keybindings.conflicts-only"));
        conflictsOnly.setToolTipText(text("keybindings.conflicts-only.tooltip"));
        conflictsOnly.addActionListener(ignored -> applyFilter());

        importProfile = new JButton(text("keybindings.import"));
        importProfile.setToolTipText(text("keybindings.import.tooltip"));
        importProfile.addActionListener(ignored -> importProfile());

        exportProfile = new JButton(text("keybindings.export"));
        exportProfile.setToolTipText(text("keybindings.export.tooltip"));
        exportProfile.addActionListener(ignored -> exportProfile());

        resetAll = new JButton(text("keybindings.reset-all"));
        resetAll.setToolTipText(text("keybindings.reset-all.tooltip"));
        resetAll.addActionListener(ignored -> resetAllBindings());

        bind = new JButton(text("keybindings.bind"));
        bind.setToolTipText(text("keybindings.bind.tooltip"));
        bind.addActionListener(ignored -> bindSelected());
        clear = new JButton(text("keybindings.clear"));
        clear.setToolTipText(text("keybindings.clear.tooltip"));
        clear.addActionListener(ignored -> mutate(row -> keybindings.reset(row.id())));
        disable = new JButton(text("keybindings.disable"));
        disable.setToolTipText(text("keybindings.disable.tooltip"));
        disable.addActionListener(ignored -> mutate(row -> keybindings.disable(row.id())));
        remove = new JButton(text("keybindings.remove"));
        remove.setToolTipText(text("keybindings.remove.tooltip"));
        remove.addActionListener(ignored -> mutate(row -> keybindings.removeRow(row.id())));
        final JButton addNative = new JButton(text("keybindings.add-native"));
        addNative.setToolTipText(text("keybindings.add-native.tooltip"));
        addNative.addActionListener(ignored -> addNativeCommand());
        final JButton refresh = new JButton(text("common.refresh"));
        refresh.addActionListener(ignored -> {
            if (feedback != null) feedback.showIdle(text("keybindings.table.hint"));
            refresh();
        });
        final JButton close = new JButton(text("common.close"));
        close.addActionListener(ignored -> {
            stopRecordKeys();
            value.setVisible(false);
        });

        final JPanel filterLeft = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 6));
        filterLeft.add(new JLabel(text("keybindings.filter")));
        filterLeft.add(filter);
        filterLeft.add(recordKeys);
        filterLeft.add(conflictsOnly);
        final JPanel profileActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 6));
        profileActions.add(importProfile);
        profileActions.add(exportProfile);
        profileActions.add(resetAll);
        final JPanel filtering = new JPanel(new BorderLayout(8, 0));
        filtering.add(filterLeft, BorderLayout.WEST);
        filtering.add(profileActions, BorderLayout.EAST);

        final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 6));
        buttons.add(bind);
        buttons.add(clear);
        buttons.add(disable);
        buttons.add(addNative);
        buttons.add(remove);
        buttons.add(refresh);
        buttons.add(close);

        feedback = new ActionFeedback(i18n);
        feedback.showIdle(text("keybindings.table.hint"));
        final JPanel bottom = new JPanel(new BorderLayout(8, 6));
        bottom.add(feedback, BorderLayout.NORTH);
        bottom.add(buttons, BorderLayout.SOUTH);

        tableEmptyState = new TableEmptyState(new JScrollPane(table));
        value.add(filtering, BorderLayout.NORTH);
        value.add(tableEmptyState, BorderLayout.CENTER);
        value.add(bottom, BorderLayout.SOUTH);
        updateTableEmptyState();
        updateButtons();
        return value;
    }

    void refresh() {
        if (model == null) return;
        model.setRows(keybindings.snapshot());
        applyFilter();
    }

    private void onFilterTextChanged() {
        if (!updatingFilterFromRecorder) {
            recordedStroke = null;
        }
        applyFilter();
    }

    private void toggleRecordKeys() {
        if (recordKeys != null && recordKeys.isSelected()) {
            startRecordKeys();
        } else {
            stopRecordKeys();
        }
    }

    private void startRecordKeys() {
        if (recordDispatcher != null) {
            return;
        }
        recordSuspension = keybindings.suspendInterception();
        recordDispatcher = event -> {
            if (event.getID() != KeyEvent.KEY_PRESSED) {
                return event.getID() == KeyEvent.KEY_TYPED;
            }
            if (event.getKeyCode() == KeyEvent.VK_ESCAPE && event.getModifiersEx() == 0) {
                stopRecordKeys();
                return true;
            }
            if (isModifier(event.getKeyCode())) {
                return true;
            }
            final KeyStroke stroke = KeyStrokeCodec.normalize(KeyStroke.getKeyStrokeForEvent(event));
            if (stroke == null || stroke.getKeyCode() == KeyEvent.VK_UNDEFINED) {
                return true;
            }
            final String encoded = KeyStrokeCodec.encode(stroke);
            recordedStroke = encoded;
            if (filterField != null) {
                updatingFilterFromRecorder = true;
                try {
                    filterField.setText(encoded);
                } finally {
                    updatingFilterFromRecorder = false;
                }
            }
            applyFilter();
            return true;
        };
        KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(recordDispatcher);
    }

    void stopRecordKeys() {
        if (recordDispatcher != null) {
            KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(recordDispatcher);
            recordDispatcher = null;
        }
        if (recordSuspension != null) {
            final Registration suspension = recordSuspension;
            recordSuspension = null;
            suspension.close();
        }
        if (recordKeys != null && recordKeys.isSelected()) {
            recordKeys.setSelected(false);
        }
    }

    private void applyFilter() {
        if (sorter == null || filterField == null || model == null) return;
        final String query = filterField.getText().trim();
        final boolean onlyConflicts = conflictsOnly != null && conflictsOnly.isSelected();
        final boolean strokeMode = recordedStroke != null && !query.isEmpty() && recordedStroke.equals(query);
        if (query.isEmpty() && !onlyConflicts) {
            sorter.setRowFilter(null);
        } else {
            final java.util.regex.Pattern textPattern = (!strokeMode && !query.isEmpty())
                    ? java.util.regex.Pattern.compile(
                            java.util.regex.Pattern.quote(query), java.util.regex.Pattern.CASE_INSENSITIVE)
                    : null;
            final String normalizedRecorded = strokeMode ? normalizeStrokeKey(recordedStroke) : "";
            sorter.setRowFilter(new RowFilter<>() {
                @Override
                public boolean include(final Entry<? extends Model, ? extends Integer> entry) {
                    final int rowIndex = entry.getIdentifier();
                    if (onlyConflicts && !model.hasCollision(rowIndex)) {
                        return false;
                    }
                    if (strokeMode) {
                        final KeybindingService.Row row = model.row(rowIndex);
                        return !row.disabled()
                                && !row.effectiveStroke().isBlank()
                                && normalizeStrokeKey(row.effectiveStroke()).equals(normalizedRecorded);
                    }
                    if (textPattern != null) {
                        for (int col = 0; col < entry.getValueCount(); col++) {
                            final String value = entry.getStringValue(col);
                            if (value != null && textPattern.matcher(value).find()) {
                                return true;
                            }
                        }
                        return false;
                    }
                    return true;
                }
            });
        }
        updateTableEmptyState();
        updateButtons();
    }

    private void updateTableEmptyState() {
        if (tableEmptyState == null || table == null || model == null) {
            return;
        }
        if (table.getRowCount() > 0) {
            tableEmptyState.showContent();
            return;
        }
        if (hasFilter()) {
            tableEmptyState.showEmpty(text("keybindings.empty.filtered"), text("common.clear-filters"), () -> {
                stopRecordKeys();
                recordedStroke = null;
                if (filterField != null) {
                    filterField.setText("");
                }
                if (conflictsOnly != null && conflictsOnly.isSelected()) {
                    conflictsOnly.setSelected(false);
                }
                applyFilter();
            });
        } else {
            tableEmptyState.showEmpty(text("keybindings.empty"));
        }
    }

    private boolean hasFilter() {
        final boolean hasText =
                filterField != null && !filterField.getText().trim().isEmpty();
        final boolean hasConflicts = conflictsOnly != null && conflictsOnly.isSelected();
        return hasText || hasConflicts;
    }

    private void updateButtons() {
        if (bind == null) return;
        final KeybindingService.Row row = selected();
        final boolean selected = row != null;
        bind.setEnabled(selected);
        clear.setEnabled(selected);
        disable.setEnabled(selected && !row.disabled());
        remove.setEnabled(selected && row.removable());
    }

    private KeybindingService.Row selected() {
        if (table == null || model == null) return null;
        final int view = table.getSelectedRow();
        return view < 0 ? null : model.row(table.convertRowIndexToModel(view));
    }

    /** Runs a row mutation then re-reads the snapshot; failures surface inline in {@link ActionFeedback}. */
    private void mutate(final java.util.function.Consumer<KeybindingService.Row> mutation) {
        final KeybindingService.Row row = selected();
        if (row == null) return;
        try {
            mutation.accept(row);
            if (feedback != null) {
                feedback.showIdle(text("keybindings.table.hint"));
            }
        } catch (RuntimeException failure) {
            if (feedback != null) {
                feedback.showError(text("keybindings.mutation-failed"), null);
            }
        }
        refresh();
    }

    private void bindSelected() {
        stopRecordKeys();
        final KeybindingService.Row row = selected();
        if (row == null) return;
        final String captured = capturer.apply(dialog, text("keybindings.capture.title"));
        if (captured == null) return;
        final List<String> colliding = model != null ? model.commandsUsingStroke(captured, row.id()) : List.of();
        if (!colliding.isEmpty()) {
            final boolean proceed = confirmer.confirm(
                    dialog,
                    text("keybindings.bind.conflict.title"),
                    i18n.format("keybindings.bind.conflict.message", captured, String.join(", ", colliding)));
            if (!proceed) return;
        }
        mutate(ignored -> keybindings.bind(row.id(), captured));
    }

    private void resetAllBindings() {
        stopRecordKeys();
        if (!confirmer.confirm(dialog, text("keybindings.reset-all.title"), text("keybindings.reset-all.confirm"))) {
            return;
        }
        try {
            keybindings.resetAll();
            if (feedback != null) {
                feedback.showIdle(text("keybindings.table.hint"));
            }
        } catch (RuntimeException failure) {
            if (feedback != null) {
                feedback.showError(text("keybindings.mutation-failed"), null);
            }
        }
        refresh();
    }

    private void importProfile() {
        stopRecordKeys();
        final Path file = fileChooser.choose(dialog, text("keybindings.import.title"), false);
        if (file == null) return;
        try {
            if (Files.isSymbolicLink(file)) {
                messenger.show(dialog, text("keybindings.import.error.title"), text("keybindings.import.error.failed"));
                return;
            }
            if (Files.size(file) > KeybindingService.MAX_PROFILE_BYTES) {
                messenger.show(
                        dialog, text("keybindings.import.error.title"), text("keybindings.import.error.too-large"));
                return;
            }
            final String json = Files.readString(file, StandardCharsets.UTF_8);
            keybindings.importProfileJson(json);
            if (feedback != null) {
                feedback.showIdle(text("keybindings.table.hint"));
            }
            refresh();
        } catch (IOException | RuntimeException failure) {
            messenger.show(dialog, text("keybindings.import.error.title"), text("keybindings.import.error.failed"));
        }
    }

    private void exportProfile() {
        stopRecordKeys();
        final Path chosen = fileChooser.choose(dialog, text("keybindings.export.title"), true);
        if (chosen == null) return;
        final Path file = chosen.getFileName() != null
                        && !chosen.getFileName()
                                .toString()
                                .toLowerCase(Locale.ROOT)
                                .endsWith(".json")
                ? chosen.resolveSibling(chosen.getFileName() + ".json")
                : chosen;
        try {
            final String json = keybindings.exportProfileJson();
            Files.writeString(file, json, StandardCharsets.UTF_8);
            if (feedback != null) {
                feedback.showIdle(text("keybindings.table.hint"));
            }
        } catch (IOException | RuntimeException failure) {
            messenger.show(dialog, text("keybindings.export.error.title"), text("keybindings.export.error.failed"));
        }
    }

    private Path chooseProfileFile(final Window owner, final String title, final boolean save) {
        final JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle(title);
        chooser.setAcceptAllFileFilterUsed(false);
        chooser.setFileFilter(new FileNameExtensionFilter(text("keybindings.profile.file-filter"), "json"));
        if (save) {
            chooser.setSelectedFile(new File("turboism-keybindings.json"));
        }
        final int result = save ? chooser.showSaveDialog(owner) : chooser.showOpenDialog(owner);
        if (result != JFileChooser.APPROVE_OPTION || chooser.getSelectedFile() == null) {
            return null;
        }
        return chooser.getSelectedFile().toPath();
    }

    private void addNativeCommand() {
        stopRecordKeys();
        final JDialog form = TurboismWindowFactory.dialog(dialog, text("keybindings.add-native.title"), true);
        form.setLayout(new BorderLayout(8, 8));
        final JTextField label = new JTextField(22);
        final JLabel key = new JLabel(text("keybindings.capture.empty"));
        final String[] captured = {null};
        final JButton record = new JButton(text("keybindings.capture.record"));
        final JButton ok = new JButton(text("common.ok"));
        final JButton cancel = new JButton(text("common.cancel"));
        ok.setEnabled(false);
        record.addActionListener(ignored -> {
            final String value = capturer.apply(form, text("keybindings.capture-native.title"));
            if (value != null) {
                captured[0] = value;
                key.setText(value);
                ok.setEnabled(!label.getText().isBlank());
            }
        });
        label.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            @Override
            public void insertUpdate(final javax.swing.event.DocumentEvent event) {
                update();
            }

            @Override
            public void removeUpdate(final javax.swing.event.DocumentEvent event) {
                update();
            }

            @Override
            public void changedUpdate(final javax.swing.event.DocumentEvent event) {
                update();
            }

            private void update() {
                ok.setEnabled(captured[0] != null && !label.getText().isBlank());
            }
        });
        final boolean[] confirmed = {false};
        ok.addActionListener(ignored -> {
            confirmed[0] = true;
            form.dispose();
        });
        cancel.addActionListener(ignored -> form.dispose());

        final JPanel fields = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 12));
        fields.add(new JLabel(text("keybindings.add-native.label")));
        fields.add(label);
        fields.add(record);
        fields.add(key);
        final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 6));
        buttons.add(ok);
        buttons.add(cancel);
        form.add(fields, BorderLayout.CENTER);
        form.add(buttons, BorderLayout.SOUTH);
        form.pack();
        form.setLocationRelativeTo(dialog);
        form.setVisible(true);
        if (!confirmed[0] || captured[0] == null) return;
        applyAddNativeCommand(label.getText().trim(), captured[0]);
    }

    void applyAddNativeCommand(final String label, final String stroke) {
        try {
            keybindings.addNativeCommand(label, stroke);
            if (feedback != null) {
                feedback.showIdle(text("keybindings.table.hint"));
            }
        } catch (RuntimeException failure) {
            if (feedback != null) {
                feedback.showError(text("keybindings.mutation-failed"), null);
            }
        }
        refresh();
    }

    /**
     * Modal keystroke recorder: suspends the global interceptor, installs a capture-only
     * dispatcher, and returns the canonical text of the first non-modifier key pressed.
     * Escape or closing the dialog cancels and yields {@code null}.
     */
    private String capture(final Window owner, final String title) {
        final Registration suspension = keybindings.suspendInterception();
        final String[] captured = {null};
        final JDialog recorder = TurboismWindowFactory.dialog(owner, title, true);
        recorder.setLayout(new BorderLayout(8, 8));
        final JLabel display = new JLabel(text("keybindings.capture.prompt"));
        display.setBorder(BorderFactory.createEmptyBorder(18, 18, 18, 18));
        final JButton cancel = new JButton(text("common.cancel"));
        cancel.addActionListener(ignored -> recorder.dispose());
        final JPanel south = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 6));
        south.add(cancel);
        recorder.add(display, BorderLayout.CENTER);
        recorder.add(south, BorderLayout.SOUTH);

        final java.awt.KeyEventDispatcher grab = event -> {
            if (event.getID() != KeyEvent.KEY_PRESSED) {
                return event.getID() == KeyEvent.KEY_TYPED;
            }
            if (event.getKeyCode() == KeyEvent.VK_ESCAPE && event.getModifiersEx() == 0) {
                recorder.dispose();
                return true;
            }
            if (isModifier(event.getKeyCode())) {
                display.setText(modifierPreview(event.getModifiersEx()));
                return true;
            }
            final KeyStroke stroke = KeyStrokeCodec.normalize(KeyStroke.getKeyStrokeForEvent(event));
            if (stroke == null || stroke.getKeyCode() == KeyEvent.VK_UNDEFINED) {
                return true;
            }
            captured[0] = KeyStrokeCodec.encode(stroke);
            recorder.dispose();
            return true;
        };
        final KeyboardFocusManager focus = KeyboardFocusManager.getCurrentKeyboardFocusManager();
        focus.addKeyEventDispatcher(grab);
        recorder.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(final WindowEvent event) {
                focus.removeKeyEventDispatcher(grab);
                suspension.close();
            }
        });
        recorder.pack();
        recorder.setSize(Math.max(360, recorder.getWidth()), recorder.getHeight());
        recorder.setLocationRelativeTo(owner);
        recorder.setVisible(true);
        return captured[0];
    }

    private static boolean isModifier(final int keyCode) {
        return keyCode == KeyEvent.VK_SHIFT
                || keyCode == KeyEvent.VK_CONTROL
                || keyCode == KeyEvent.VK_ALT
                || keyCode == KeyEvent.VK_META
                || keyCode == KeyEvent.VK_ALT_GRAPH;
    }

    private String modifierPreview(final int modifiersEx) {
        final StringBuilder text = new StringBuilder();
        if ((modifiersEx & InputEvent.CTRL_DOWN_MASK) != 0) text.append("Ctrl+");
        if ((modifiersEx & InputEvent.ALT_DOWN_MASK) != 0) text.append("Alt+");
        if ((modifiersEx & InputEvent.SHIFT_DOWN_MASK) != 0) text.append("Shift+");
        if ((modifiersEx & InputEvent.META_DOWN_MASK) != 0) text.append("Meta+");
        return text.append('…').toString();
    }

    private String text(final String key) {
        return i18n.text(key);
    }

    private static String normalizeStrokeKey(final String stroke) {
        if (stroke == null || stroke.isBlank()) {
            return "";
        }
        try {
            return KeyStrokeCodec.display(stroke);
        } catch (RuntimeException ignored) {
            return stroke.trim();
        }
    }

    private static String displayCommandName(final KeybindingService.Row row) {
        if (row.scope() == KeybindingService.Scope.PLUGIN) {
            final String label = row.label().isBlank() ? row.actionId() : row.label();
            if (!row.owner().isBlank() && !row.owner().equals(label)) {
                return row.owner() + ": " + label;
            }
            return label;
        }
        return row.label().isBlank() ? row.id() : row.label();
    }

    /** The row table: scope, command, effective shortcut, conflict marker. */
    private final class Model extends AbstractTableModel {
        private final String[] columns = {
            text("keybindings.column.scope"),
            text("keybindings.column.command"),
            text("keybindings.column.shortcut"),
            text("keybindings.column.conflict")
        };
        private List<KeybindingService.Row> rows = List.of();
        private Map<String, List<KeybindingService.Row>> byStroke = Map.of();

        void setRows(final List<KeybindingService.Row> value) {
            rows = List.copyOf(value);
            final Map<String, List<KeybindingService.Row>> grouped = new LinkedHashMap<>();
            for (final KeybindingService.Row row : rows) {
                if (row.disabled() || row.effectiveStroke().isBlank()) {
                    continue;
                }
                final String key = normalizeStrokeKey(row.effectiveStroke());
                if (!key.isBlank()) {
                    grouped.computeIfAbsent(key, ignored -> new ArrayList<>()).add(row);
                }
            }
            byStroke = grouped;
            fireTableDataChanged();
        }

        KeybindingService.Row row(final int index) {
            return rows.get(index);
        }

        List<String> collidingCommands(final int index) {
            final KeybindingService.Row row = rows.get(index);
            final List<String> peers = row.disabled() || row.effectiveStroke().isBlank()
                    ? List.of()
                    : commandsUsingStroke(row.effectiveStroke(), row.id());
            if (!peers.isEmpty()) {
                return peers;
            }
            if (row.conflict() && !row.conflictWinner().isBlank()) {
                return List.of(row.conflictWinner());
            }
            return List.of();
        }

        List<String> commandsUsingStroke(final String stroke, final String excludeRowId) {
            final String key = normalizeStrokeKey(stroke);
            if (key.isBlank()) {
                return List.of();
            }
            final List<KeybindingService.Row> matches = byStroke.get(key);
            if (matches == null || matches.isEmpty()) {
                return List.of();
            }
            final Set<String> names = new LinkedHashSet<>();
            for (final KeybindingService.Row candidate : matches) {
                if (!candidate.id().equals(excludeRowId)) {
                    names.add(displayCommandName(candidate));
                }
            }
            return List.copyOf(names);
        }

        boolean hasCollision(final int index) {
            return rows.get(index).conflict() || !collidingCommands(index).isEmpty();
        }

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return columns.length;
        }

        @Override
        public String getColumnName(final int column) {
            return columns[column];
        }

        @Override
        public Object getValueAt(final int index, final int column) {
            final KeybindingService.Row row = rows.get(index);
            return switch (column) {
                case 0 ->
                    row.scope() == KeybindingService.Scope.PLUGIN ? row.owner() : text("keybindings.scope.native");
                case 1 -> row.label();
                case 2 -> row.disabled() ? text("keybindings.disabled") : row.effectiveStroke();
                default -> {
                    final List<String> colliding = collidingCommands(index);
                    if (!colliding.isEmpty()) {
                        yield i18n.format("keybindings.conflict.with", String.join(", ", colliding));
                    }
                    yield row.conflict() ? text("keybindings.conflict") : "";
                }
            };
        }
    }
}
