package dev.turboism.shell.keybindings;

import dev.turboism.internal.core.KeybindingService;
import dev.turboism.keybinding.KeyStrokeCodec;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.shell.shared.ActionFeedback;
import dev.turboism.shell.shared.CoreDialogs;
import dev.turboism.shell.shared.TableEmptyState;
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
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiFunction;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JDialog;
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
public final class KeybindingsWindow implements AutoCloseable {

    private static final String TRANSFER_THREAD_NAME = "turboism-keybindings-transfer";
    static final String CONFLICT_BANNER_NAME = "keybindings.import.preview.conflicts-banner";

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

    @FunctionalInterface
    interface ImportPreviewConfirmer {
        boolean confirm(Window owner, KeybindingService.ProfileImportPreview preview);
    }

    private final PluginLocalization i18n;
    private final KeybindingService keybindings;
    private final BiFunction<Window, String, String> capturer;
    private final ConfirmPrompt confirmer;
    private final ExecutorService ownedTransferExecutor;
    private final KeybindingsTransferCoordinator transferCoordinator;
    private final AtomicBoolean closed = new AtomicBoolean();
    private JDialog dialog;
    private KeybindingsTableModel model;
    private JTable table;
    private TableRowSorter<KeybindingsTableModel> sorter;
    private JTextField filterField;
    private JToggleButton recordKeys;
    private JCheckBox conflictsOnly;
    private TableEmptyState tableEmptyState;
    private ActionFeedback feedback;
    private JButton bind;
    private JButton clear;
    private JButton disable;
    private JButton remove;
    private JButton addNative;
    private JButton refreshButton;
    private JButton resetAll;
    private JButton importProfile;
    private JButton exportProfile;
    private KeyRecordingSession recordSession;
    private java.util.function.Predicate<Window> activeWindowPredicate = KeyRecordingSession::isWindowActive;
    private String recordedStroke;
    private boolean updatingFilterFromRecorder;

    /**
     * Creates the keybindings editor window.
     *
     * @param i18n the i18n
     * @param keybindings the keybindings
     */
    public KeybindingsWindow(final PluginLocalization i18n, final KeybindingService keybindings) {
        this(i18n, keybindings, null, null, null, null, null, null);
    }

    /**
     * Creates the keybindings editor window with a custom transfer executor.
     *
     * @param i18n the i18n
     * @param keybindings the keybindings
     * @param transferExecutor the transfer executor
     */
    public KeybindingsWindow(
            final PluginLocalization i18n, final KeybindingService keybindings, final Executor transferExecutor) {
        this(i18n, keybindings, null, null, null, null, transferExecutor, null);
    }

    KeybindingsWindow(
            final PluginLocalization i18n,
            final KeybindingService keybindings,
            final BiFunction<Window, String, String> capturer) {
        this(i18n, keybindings, capturer, null, null, null, null, null);
    }

    KeybindingsWindow(
            final PluginLocalization i18n,
            final KeybindingService keybindings,
            final BiFunction<Window, String, String> capturer,
            final ConfirmPrompt confirmer,
            final MessagePrompt messenger,
            final FilePrompt fileChooser) {
        this(i18n, keybindings, capturer, confirmer, messenger, fileChooser, null, null);
    }

    KeybindingsWindow(
            final PluginLocalization i18n,
            final KeybindingService keybindings,
            final BiFunction<Window, String, String> capturer,
            final ConfirmPrompt confirmer,
            final MessagePrompt messenger,
            final FilePrompt fileChooser,
            final Executor transferExecutor,
            final ImportPreviewConfirmer previewConfirmer) {
        this.i18n = Objects.requireNonNull(i18n, "i18n");
        this.keybindings = Objects.requireNonNull(keybindings, "keybindings");
        this.capturer = capturer != null ? capturer : this::capture;
        this.confirmer = confirmer != null ? confirmer : CoreDialogs::confirm;
        final MessagePrompt resolvedMessenger = messenger != null ? messenger : CoreDialogs::message;
        final Executor resolvedTransferExecutor;
        if (transferExecutor != null) {
            resolvedTransferExecutor = transferExecutor;
            this.ownedTransferExecutor = null;
        } else {
            this.ownedTransferExecutor =
                    RuntimeThreads.serialLane(RuntimeThreads.daemonThreadsWithFixedName(TRANSFER_THREAD_NAME));
            resolvedTransferExecutor = this.ownedTransferExecutor;
        }
        this.transferCoordinator = new KeybindingsTransferCoordinator(
                this.i18n,
                this.keybindings,
                this.confirmer,
                resolvedMessenger,
                fileChooser,
                resolvedTransferExecutor,
                previewConfirmer,
                new KeybindingsTransferCoordinator.Host() {
                    @Override
                    public boolean isClosed() {
                        return closed.get();
                    }

                    @Override
                    public boolean isUiAlive() {
                        return KeybindingsWindow.this.isUiAlive();
                    }

                    @Override
                    public Window resolveDialogOwner() {
                        return KeybindingsWindow.this.resolveDialogOwner();
                    }

                    @Override
                    public ActionFeedback feedback() {
                        return feedback;
                    }

                    @Override
                    public int shadowedCount() {
                        return model == null ? 0 : model.shadowedCount();
                    }

                    @Override
                    public void stopRecordKeys() {
                        KeybindingsWindow.this.stopRecordKeys();
                    }

                    @Override
                    public void refresh() {
                        KeybindingsWindow.this.refresh();
                    }

                    @Override
                    public void showOnlyConflicts() {
                        KeybindingsWindow.this.showOnlyConflicts();
                    }

                    @Override
                    public void applyTransferBusyOnEdt(final boolean busy, final String busyMessage) {
                        KeybindingsWindow.this.applyTransferBusyOnEdt(busy, busyMessage);
                    }
                });
    }

    /** Opens or brings forward the keybindings window. */
    public void show() {
        CoreDialogs.onEdt(() -> {
            if (closed.get()) return;
            if (dialog == null) dialog = createDialog();
            if (feedback != null && !isTransferInProgress()) {
                feedback.showIdle(text("keybindings.table.hint"));
            }
            refresh();
            CoreDialogs.show(dialog);
        });
    }

    /**
     * Opens or brings forward the keybindings window targeting a specific row or fallback query.
     *
     * @param targetRowId the target row id
     * @param fallbackQuery the fallback query
     */
    public void show(final String targetRowId, final String fallbackQuery) {
        CoreDialogs.onEdt(() -> {
            if (closed.get()) return;
            if (dialog == null) dialog = createDialog();
            stopRecordKeys();
            recordedStroke = null;
            if (conflictsOnly != null && conflictsOnly.isSelected()) {
                conflictsOnly.setSelected(false);
            }
            refresh();
            final boolean matched = KeybindingsTargetSelector.selectOrFallback(
                    targetRowId,
                    fallbackQuery,
                    model == null ? 0 : model.getRowCount(),
                    model::row,
                    filterField,
                    table,
                    this::applyFilter,
                    this::updateButtons,
                    feedback != null && !isTransferInProgress(),
                    this::text,
                    (key, args) -> i18n.format(key, args),
                    hint -> feedback.showIdle(hint));
            CoreDialogs.show(dialog);
            if (matched && table != null) {
                table.requestFocusInWindow();
            } else if (filterField != null) {
                filterField.requestFocusInWindow();
            }
        });
    }

    @Override
    public void close() {
        closed.set(true);
        if (ownedTransferExecutor != null) {
            ownedTransferExecutor.shutdownNow();
        }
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
            addNative = null;
            refreshButton = null;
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
            public void windowDeactivated(final WindowEvent event) {
                stopRecordKeys();
            }

            @Override
            public void windowClosing(final WindowEvent event) {
                stopRecordKeys();
            }

            @Override
            public void windowClosed(final WindowEvent event) {
                stopRecordKeys();
            }
        });
        value.addWindowFocusListener(new WindowAdapter() {
            @Override
            public void windowLostFocus(final WindowEvent event) {
                stopRecordKeys();
            }
        });

        model = new KeybindingsTableModel(i18n);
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
                if (isTransferInProgress() || !table.isEnabled()) return;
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
        addNative = new JButton(text("keybindings.add-native"));
        addNative.setToolTipText(text("keybindings.add-native.tooltip"));
        addNative.addActionListener(ignored -> addNativeCommand());
        refreshButton = new JButton(text("common.refresh"));
        refreshButton.addActionListener(ignored -> {
            if (isTransferInProgress()) return;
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
        buttons.add(refreshButton);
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
        this.dialog = value;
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
        if (recordSession != null && !recordSession.isClosed()) {
            return;
        }
        if (dialog == null) {
            if (recordKeys != null && recordKeys.isSelected()) {
                recordKeys.setSelected(false);
            }
            return;
        }
        recordSession = KeyRecordingSession.start(
                KeyboardFocusManager.getCurrentKeyboardFocusManager(),
                () -> activeWindowPredicate.test(dialog),
                keybindings,
                event -> {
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
                },
                this::onRecordSessionClosed);
    }

    private void onRecordSessionClosed() {
        recordSession = null;
        if (recordKeys != null && recordKeys.isSelected()) {
            recordKeys.setSelected(false);
        }
    }

    void stopRecordKeys() {
        final KeyRecordingSession session = recordSession;
        recordSession = null;
        if (session != null) {
            session.close();
        }
        if (recordKeys != null && recordKeys.isSelected()) {
            recordKeys.setSelected(false);
        }
    }

    /** Package-private accessor for tests inspecting active recording session state. */
    KeyRecordingSession recordSession() {
        return recordSession;
    }

    /** Package-private test seam for headless/raw-Xvfb environments without an X11 window manager. */
    void setActiveWindowPredicateForTest(final java.util.function.Predicate<Window> predicate) {
        this.activeWindowPredicate = Objects.requireNonNull(predicate, "predicate");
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
            final String normalizedRecorded =
                    strokeMode ? KeybindingsTableModel.normalizeStrokeKey(recordedStroke) : "";
            sorter.setRowFilter(new RowFilter<>() {
                @Override
                public boolean include(final Entry<? extends KeybindingsTableModel, ? extends Integer> entry) {
                    final int rowIndex = entry.getIdentifier();
                    if (onlyConflicts && !model.hasCollision(rowIndex)) {
                        return false;
                    }
                    if (strokeMode) {
                        final KeybindingService.Row row = model.row(rowIndex);
                        return !row.disabled()
                                && !row.effectiveStroke().isBlank()
                                && KeybindingsTableModel.normalizeStrokeKey(row.effectiveStroke())
                                        .equals(normalizedRecorded);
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
        final boolean busy = isTransferInProgress();
        final KeybindingService.Row row = selected();
        final boolean selected = !busy && row != null;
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
        if (isTransferInProgress()) return;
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
        if (isTransferInProgress()) return;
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
        if (isTransferInProgress()) return;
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
        transferCoordinator.importProfile();
    }

    private void exportProfile() {
        transferCoordinator.exportProfile();
    }

    private void showOnlyConflicts() {
        if (!isUiAlive()) return;
        stopRecordKeys();
        recordedStroke = null;
        if (filterField != null && !filterField.getText().isEmpty()) {
            filterField.setText("");
        }
        if (conflictsOnly != null && !conflictsOnly.isSelected()) {
            conflictsOnly.setSelected(true);
        }
        applyFilter();
    }

    private boolean isUiAlive() {
        return !closed.get() && dialog != null;
    }

    private Window resolveDialogOwner() {
        return dialog != null && dialog.isDisplayable() ? dialog : null;
    }

    boolean isTransferInProgress() {
        return transferCoordinator.isTransferInProgress();
    }

    private void applyTransferBusyOnEdt(final boolean busy, final String busyMessage) {
        final boolean enabled = !busy;
        if (importProfile != null) importProfile.setEnabled(enabled);
        if (exportProfile != null) exportProfile.setEnabled(enabled);
        if (resetAll != null) resetAll.setEnabled(enabled);
        if (addNative != null) addNative.setEnabled(enabled);
        if (refreshButton != null) refreshButton.setEnabled(enabled);
        if (table != null) table.setEnabled(enabled);
        updateButtons();
        if (busy && feedback != null && busyMessage != null) {
            feedback.showBusy(busyMessage);
        }
    }

    JDialog createImportPreviewDialog(
            final Window owner, final KeybindingService.ProfileImportPreview preview, final boolean[] accepted) {
        return transferCoordinator.createImportPreviewDialog(owner, preview, accepted);
    }

    private void addNativeCommand() {
        if (isTransferInProgress()) return;
        stopRecordKeys();
        final JTextField label = new JTextField(22);
        final String[] captured = {null};
        final boolean[] confirmed = {false};
        final JDialog form = createAddNativeCommandDialog(dialog, label, captured, confirmed);
        if (form == null) {
            return;
        }
        try {
            form.setVisible(true);
        } finally {
            if (form.isDisplayable()) {
                form.dispose();
            }
        }
        if (!confirmed[0] || captured[0] == null) return;
        applyAddNativeCommand(label.getText().trim(), captured[0]);
    }

    /** Builds the modal Add Native Command dialog (package-private for UI verification). */
    JDialog createAddNativeCommandDialog(
            final Window owner, final JTextField label, final String[] captured, final boolean[] confirmed) {
        final JDialog form = CoreDialogs.createModal(owner, text("keybindings.add-native.title"));
        if (form == null) {
            return null;
        }
        final Runnable cancelForm = () -> {
            confirmed[0] = false;
            form.dispose();
        };
        CoreDialogs.installEscapeCancel(form, cancelForm);
        form.setLayout(new BorderLayout(8, 8));
        final JLabel key = new JLabel(text("keybindings.capture.empty"));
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
        ok.addActionListener(ignored -> {
            confirmed[0] = true;
            form.dispose();
        });
        cancel.addActionListener(ignored -> cancelForm.run());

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
        form.setLocationRelativeTo(owner);
        return form;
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
    String capture(final Window owner, final String title) {
        final JDialog recorder = CoreDialogs.createModal(owner, title);
        if (recorder == null) {
            return null;
        }
        final String[] captured = {null};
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
        recorder.pack();
        recorder.setSize(Math.max(360, recorder.getWidth()), recorder.getHeight());
        recorder.setLocationRelativeTo(owner);
        try (KeyRecordingSession session = KeyRecordingSession.start(recorder, keybindings, grab, null)) {
            recorder.addWindowListener(new WindowAdapter() {
                @Override
                public void windowClosing(final WindowEvent event) {
                    session.close();
                }

                @Override
                public void windowClosed(final WindowEvent event) {
                    session.close();
                }
            });
            try {
                recorder.setVisible(true);
            } finally {
                session.close();
                if (recorder.isDisplayable()) {
                    recorder.dispose();
                }
            }
        }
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
}
