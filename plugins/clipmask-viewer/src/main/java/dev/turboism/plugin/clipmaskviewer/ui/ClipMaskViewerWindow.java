package dev.turboism.plugin.clipmaskviewer.ui;

import dev.turboism.plugin.clipmaskviewer.domain.ClipMaskAnalyzer;
import dev.turboism.plugin.clipmaskviewer.domain.ClipMaskEditCoordinator;
import dev.turboism.plugin.clipmaskviewer.domain.ClipMaskEditCoordinator.EditResult;
import dev.turboism.plugin.clipmaskviewer.domain.ClipMaskRecordAdapter;
import dev.turboism.plugin.clipmaskviewer.domain.ClipMaskViewerState;
import dev.turboism.plugin.clipmaskviewer.domain.SelectionSyncGuard;
import dev.turboism.sdk.ClipMaskTargetKind;
import dev.turboism.sdk.cubism.SelectionSnapshot;
import dev.turboism.sdk.cubism.model.ModelSelectionResult;
import dev.turboism.sdk.cubism.service.clipmask.CubismClipMaskService.ClipMaskRecord;
import dev.turboism.sdk.cubism.service.query.SelectionSummary;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.StatusNotification;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.UiHostColorMode;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JSlider;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.RowFilter;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableRowSorter;

/**
 * Clip-mask inspector and authoring window, a MODELESS JDialog.
 *
 * <p>Three modes — Graph, mask table, and user table — with statistics, conflict batch selection
 * and one-click order normalization, event-driven bidirectional Cubism Editor selection sync with
 * echo prevention, and transactional inline mask editing (remove single mask, toggle inverted,
 * clear all) plus GUID copy.</p>
 */
public final class ClipMaskViewerWindow extends JDialog implements WindowView {

    private static final String MODE_GRAPH = "graph";
    private static final String MODE_TABLE_MASK = "tmask";
    private static final String MODE_TABLE_USER = "tuser";
    private static final String STATUS_NOTIFY_ID = "clipmask-viewer.status";
    private static final String ESCAPE_ACTION_KEY = "clipmask-viewer.close-on-escape";
    private static final int MAX_CONFIRM_SAMPLE_NAMES = 5;

    /** Confirmation prompt strategy for destructive clip-mask authoring actions. */
    @FunctionalInterface
    interface ConfirmationPrompter {
        boolean confirm(Component parent, String title, String message);
    }

    /** Localization. */
    private final PluginLocalization localization;
    /** Context. */
    private final PluginContext context;
    /** Logger. */
    private final PluginLogger logger;
    /** Refresh action. */
    private final Runnable refreshAction;
    /** On closed callback. */
    private final Runnable onClosed;
    /** Domain state. */
    private final ClipMaskViewerState state = new ClipMaskViewerState();
    /** Selection and authoring coordinator. */
    private final ClipMaskEditCoordinator coordinator;
    /** Confirmation strategy for destructive edits. */
    private final ConfirmationPrompter confirmationPrompter;
    /** Echo-loop prevention guard for selection sync. */
    private final SelectionSyncGuard selectionGuard = new SelectionSyncGuard();
    /** Released flag. */
    private boolean released;
    /** Whether the shared status banner currently shows an unavailable warning. */
    private boolean statusBannerUnavailable;
    /** Active view mode card key. */
    private String activeMode = MODE_GRAPH;
    /** Currently active selected ArtMesh GUID. */
    private String activeSelectedGuid;

    /** Count label. */
    private final JLabel countLabel;
    /** Order conflict label. */
    private final JLabel orderConflictLabel;
    /** Select conflicting ArtMeshes button. */
    private final JButton selectConflictsButton;
    /** Normalize mask order conflicts button. */
    private final JButton normalizeConflictsButton;
    /** Focus viewport on selection toggle. */
    private final JCheckBox focusViewportCheckBox;
    /** Read-only status badge label. */
    private final JLabel readOnlyLabel;
    /** Copy GUID action button. */
    private final JButton copyGuidButton;
    /** Select all users of selected mask button. */
    private final JButton selectUsersButton;
    /** Toggle inverted mask action button. */
    private final JButton toggleInvertButton;
    /** Remove selected mask relation button. */
    private final JButton removeMaskButton;
    /** Clear all masks action button. */
    private final JButton clearMasksButton;
    /** Loading label. */
    private final JLabel loadingLabel;
    /** Graph panel. */
    private final GraphPanel graphPanel;
    /** Mask-primary table model. */
    private final ClipMaskTableModels.MaskPrimaryTableModel maskModel;
    /** User-primary table model. */
    private final ClipMaskTableModels.UserPrimaryTableModel userModel;
    /** Mask-primary table. */
    private final JTable maskTable;
    /** User-primary table. */
    private final JTable userTable;
    /** Center view card layout. */
    private final CardLayout cards;
    /** Center panel. */
    private final JPanel center;

    /** Active status notification registration. */
    private Registration activeStatusRegistration;

    /**
     * Creates a new {@code ClipMaskViewerWindow} instance.
     *
     * @param localization the localization
     * @param context the context
     * @param refreshAction the refresh action
     * @param onClosed the on closed
     */
    public ClipMaskViewerWindow(
            final PluginLocalization localization,
            final PluginContext context,
            final Runnable refreshAction,
            final Runnable onClosed) {
        this(localization, context, refreshAction, onClosed, ClipMaskViewerWindow::showConfirmDialog);
    }

    ClipMaskViewerWindow(
            final PluginLocalization localization,
            final PluginContext context,
            final Runnable refreshAction,
            final Runnable onClosed,
            final ConfirmationPrompter confirmationPrompter) {
        super((java.awt.Frame) null, localization.text("window.title"), false);
        TurboismWindowFactory.style(this);
        this.localization = Objects.requireNonNull(localization, "localization");
        this.context = Objects.requireNonNull(context, "context");
        this.logger = context.logger();
        this.refreshAction = Objects.requireNonNull(refreshAction, "refreshAction");
        this.onClosed = Objects.requireNonNull(onClosed, "onClosed");
        this.confirmationPrompter = Objects.requireNonNull(confirmationPrompter, "confirmationPrompter");
        this.coordinator = new ClipMaskEditCoordinator(context);
        setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);

        final JPanel root = new JPanel(new BorderLayout(0, 6));
        root.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        final JPanel topBar = new JPanel(new BorderLayout(0, 4));
        final JPanel modePanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        final JToggleButton btnGraph = new JToggleButton(localization.text("mode.graph"));
        final JToggleButton btnTableMask = new JToggleButton(localization.text("mode.table.mask"));
        final JToggleButton btnTableUser = new JToggleButton(localization.text("mode.table.user"));
        btnGraph.setSelected(true);
        final ButtonGroup group = new ButtonGroup();
        group.add(btnGraph);
        group.add(btnTableMask);
        group.add(btnTableUser);
        modePanel.add(btnGraph);
        modePanel.add(btnTableMask);
        modePanel.add(btnTableUser);
        modePanel.add(Box.createHorizontalStrut(8));
        final JButton refreshButton = new JButton(localization.text("action.refresh"));
        modePanel.add(refreshButton);
        final JCheckBox showUnrelated = new JCheckBox(localization.text("checkbox.show.unrelated"), false);
        modePanel.add(showUnrelated);
        focusViewportCheckBox = new JCheckBox(localization.text("checkbox.focus.viewport"), false);
        modePanel.add(focusViewportCheckBox);

        final JPanel infoRow = new JPanel(new BorderLayout(8, 0));
        countLabel = new JLabel();
        countLabel.setFont(countLabel.getFont().deriveFont(Font.BOLD, 12f));
        final JPanel conflictBar = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        orderConflictLabel = new JLabel();
        orderConflictLabel.setFont(orderConflictLabel.getFont().deriveFont(Font.PLAIN, 11f));
        orderConflictLabel.setForeground(orderConflictColor(TurboismThemeTokens.currentColorMode()));
        selectConflictsButton = new JButton(localization.text("action.select.conflicts"));
        selectConflictsButton.setVisible(false);
        normalizeConflictsButton = new JButton(localization.text("action.normalize.conflicts"));
        normalizeConflictsButton.setVisible(false);
        conflictBar.add(orderConflictLabel);
        conflictBar.add(selectConflictsButton);
        conflictBar.add(normalizeConflictsButton);

        infoRow.add(countLabel, BorderLayout.WEST);
        infoRow.add(conflictBar, BorderLayout.EAST);

        topBar.add(modePanel, BorderLayout.NORTH);
        topBar.add(infoRow, BorderLayout.SOUTH);
        root.add(topBar, BorderLayout.NORTH);

        cards = new CardLayout();
        center = new JPanel(cards);
        graphPanel = new GraphPanel(
                state,
                localization,
                guid -> onViewerSelectedGuid(guid, focusViewportCheckBox.isSelected()),
                guid -> onViewerSelectedGuid(guid, true),
                this::showGraphContextMenu);
        graphPanel.setShowUnrelated(false);
        maskModel = new ClipMaskTableModels.MaskPrimaryTableModel(state, localization);
        userModel = new ClipMaskTableModels.UserPrimaryTableModel(state, localization);
        maskTable = buildTable(maskModel);
        userTable = buildTable(userModel);
        wireTableInteractions(maskTable, true);
        wireTableInteractions(userTable, false);

        final JPanel centerContainer = new JPanel(new BorderLayout(0, 6));
        loadingLabel = new JLabel(localization.text("status.loading"), JLabel.CENTER);
        loadingLabel.setFont(loadingLabel.getFont().deriveFont(Font.BOLD, 13f));
        loadingLabel.setOpaque(true);
        applyStatusBannerColors(loadingLabel, false, TurboismThemeTokens.currentColorMode());
        center.add(new JScrollPane(graphPanel), MODE_GRAPH);
        center.add(new JScrollPane(maskTable), MODE_TABLE_MASK);
        center.add(new JScrollPane(userTable), MODE_TABLE_USER);
        centerContainer.add(loadingLabel, BorderLayout.NORTH);
        centerContainer.add(center, BorderLayout.CENTER);
        root.add(centerContainer, BorderLayout.CENTER);

        final JPanel footer = new JPanel(new BorderLayout(0, 4));
        final JPanel actionRow = new JPanel(new BorderLayout(8, 0));
        final JPanel actionBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        copyGuidButton = new JButton(localization.text("action.copy.guid"));
        selectUsersButton = new JButton(localization.text("action.select.users"));
        toggleInvertButton = new JButton(localization.text("action.toggle.invert"));
        removeMaskButton = new JButton(localization.text("action.remove.mask"));
        clearMasksButton = new JButton(localization.text("action.clear.masks"));
        readOnlyLabel = new JLabel(localization.text("status.readonly"));
        readOnlyLabel.setFont(readOnlyLabel.getFont().deriveFont(Font.ITALIC, 11f));
        readOnlyLabel.setForeground(TurboismThemeTokens.textMuted(TurboismThemeTokens.currentColorMode()));
        actionBar.add(copyGuidButton);
        actionBar.add(selectUsersButton);
        actionBar.add(toggleInvertButton);
        actionBar.add(removeMaskButton);
        actionBar.add(clearMasksButton);
        actionRow.add(actionBar, BorderLayout.WEST);
        actionRow.add(readOnlyLabel, BorderLayout.EAST);
        footer.add(actionRow, BorderLayout.NORTH);

        // The target-kind and text filter bars stay in every mode, and the zoom controls appear in graph mode only.
        final JPanel kindFilterBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        kindFilterBar.add(new JLabel(localization.text("filter.kind.label")));
        final Map<ClipMaskTargetKind, JCheckBox> kindCheckBoxes = new EnumMap<>(ClipMaskTargetKind.class);
        final Runnable applyTargetKinds = () -> {
            final EnumSet<ClipMaskTargetKind> allowed = EnumSet.noneOf(ClipMaskTargetKind.class);
            for (var entry : kindCheckBoxes.entrySet()) {
                if (entry.getValue().isSelected()) {
                    allowed.add(entry.getKey());
                }
            }
            selectionGuard.runSuppressed(() -> {
                graphPanel.setAllowedTargetKinds(allowed);
                maskModel.setAllowedTargetKinds(allowed);
                userModel.setAllowedTargetKinds(allowed);
            });
            updateSelectionActionStates();
        };
        for (ClipMaskTargetKind kind : ClipMaskTargetKind.values()) {
            final JCheckBox box = new JCheckBox(ClipMaskRecordAdapter.targetKindLabel(kind, localization), true);
            box.addActionListener(ignored -> applyTargetKinds.run());
            kindCheckBoxes.put(kind, box);
            kindFilterBar.add(box);
        }
        final JPanel zoomBar = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        final JPanel filterBar = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        final JTextField filterField = new JTextField(18);
        filterField.setPreferredSize(new Dimension(200, filterField.getPreferredSize().height));
        filterField.setToolTipText(localization.text("filter.label"));
        final TableRowSorter<ClipMaskTableModels.MaskPrimaryTableModel> maskSorter = new TableRowSorter<>(maskModel);
        final TableRowSorter<ClipMaskTableModels.UserPrimaryTableModel> userSorter = new TableRowSorter<>(userModel);
        maskTable.setRowSorter(maskSorter);
        userTable.setRowSorter(userSorter);
        final Runnable applyFilter = () -> {
            final String query = filterField.getText().trim();
            graphPanel.setFilter(query);
            final RowFilter<javax.swing.table.TableModel, Integer> rowFilter =
                    query.isEmpty() ? null : RowFilter.regexFilter("(?iu)" + java.util.regex.Pattern.quote(query));
            selectionGuard.runSuppressed(() -> {
                maskSorter.setRowFilter(rowFilter);
                userSorter.setRowFilter(rowFilter);
            });
            updateSelectionActionStates();
        };
        filterField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(final DocumentEvent event) {
                applyFilter.run();
            }

            @Override
            public void removeUpdate(final DocumentEvent event) {
                applyFilter.run();
            }

            @Override
            public void changedUpdate(final DocumentEvent event) {
                applyFilter.run();
            }
        });
        filterBar.add(filterField);
        filterBar.add(zoomBar);
        final JSlider zoomSlider = new JSlider(20, 400, 100);
        zoomSlider.setPaintTicks(true);
        zoomSlider.setMajorTickSpacing(20);
        zoomSlider.setPaintLabels(false);
        zoomSlider.setPreferredSize(new Dimension(160, zoomSlider.getPreferredSize().height));
        zoomSlider.setToolTipText(localization.text("zoom.slider"));
        final JLabel zoomPercentLabel = new JLabel("100%");
        zoomPercentLabel.setFont(zoomPercentLabel.getFont().deriveFont(Font.PLAIN, 11f));
        zoomBar.add(zoomSlider);
        zoomBar.add(zoomPercentLabel);
        final JPanel bottomRow = new JPanel(new BorderLayout(8, 0));
        bottomRow.add(kindFilterBar, BorderLayout.WEST);
        bottomRow.add(filterBar, BorderLayout.CENTER);
        footer.add(bottomRow, BorderLayout.SOUTH);
        root.add(footer, BorderLayout.SOUTH);

        // The value applies live during a drag, because the adjusting phase also fires the ChangeListener.
        zoomSlider.addChangeListener(event -> {
            final double target = zoomSlider.getValue() / 100.0;
            if (Math.abs(target - graphPanel.scale()) < 1e-9) {
                return; // Recursion guard: a listener write-back with the same value short-circuits.
            }
            graphPanel.setViewScale(target);
        });
        graphPanel.setViewScaleListener(scale -> {
            zoomSlider.setValue((int) Math.round(scale * 100));
            zoomPercentLabel.setText(String.format("%.0f%%", scale * 100));
        });

        btnGraph.addActionListener(ignored -> {
            activeMode = MODE_GRAPH;
            cards.show(center, MODE_GRAPH);
            zoomBar.setVisible(true);
            activeSelectedGuid = graphPanel.selectedGuid();
            updateSelectionActionStates();
        });
        btnTableMask.addActionListener(ignored -> {
            activeMode = MODE_TABLE_MASK;
            cards.show(center, MODE_TABLE_MASK);
            zoomBar.setVisible(false);
            activeSelectedGuid = selectedMaskTableGuid();
            updateSelectionActionStates();
        });
        btnTableUser.addActionListener(ignored -> {
            activeMode = MODE_TABLE_USER;
            cards.show(center, MODE_TABLE_USER);
            zoomBar.setVisible(false);
            final ClipMaskRecord selected = selectedUserTableRecord();
            activeSelectedGuid = selected == null ? null : selected.guid();
            updateSelectionActionStates();
        });
        refreshButton.addActionListener(ignored -> refreshAction.run());
        showUnrelated.addActionListener(ignored -> {
            graphPanel.setShowUnrelated(showUnrelated.isSelected());
            graphPanel.rebuild();
            graphPanel.repaint();
        });

        selectConflictsButton.addActionListener(
                ignored -> selectAllConflictArtMeshes(focusViewportCheckBox.isSelected()));
        normalizeConflictsButton.addActionListener(ignored -> normalizeAllOrderConflicts());
        copyGuidButton.addActionListener(ignored -> {
            final String guid = currentSelectedGuid();
            if (guid != null) {
                copyGuid(guid);
            }
        });
        selectUsersButton.addActionListener(ignored -> {
            final String guid = currentSelectedGuid();
            if (guid != null) {
                selectMaskUsers(guid, focusViewportCheckBox.isSelected());
            }
        });
        toggleInvertButton.addActionListener(ignored -> {
            final ClipMaskRecord record = currentSelectedRecord();
            if (record != null) {
                toggleInvertedMask(record);
            }
        });
        removeMaskButton.addActionListener(ignored -> {
            final ClipMaskRecord record = currentSelectedRecord();
            if (record != null && record.hasMasks()) {
                final JPopupMenu popup = new JPopupMenu();
                populateRemoveMaskItems(popup, record);
                popup.show(removeMaskButton, 0, -popup.getPreferredSize().height);
            }
        });
        clearMasksButton.addActionListener(ignored -> {
            final ClipMaskRecord record = currentSelectedRecord();
            if (record != null) {
                clearAllMasks(record);
            }
        });

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(final WindowEvent event) {
                release();
                onClosed.run();
            }
        });
        getRootPane()
                .registerKeyboardAction(
                        ignored -> dispose(),
                        ESCAPE_ACTION_KEY,
                        KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                        JComponent.WHEN_IN_FOCUSED_WINDOW);

        updateSelectionActionStates();
        setContentPane(root);
        setSize(new Dimension(1020, 660));
        setLocationByPlatform(true);
    }

    @Override
    public void showAndFront() {
        final UiHostColorMode mode = TurboismThemeTokens.currentColorMode();
        orderConflictLabel.setForeground(orderConflictColor(mode));
        readOnlyLabel.setForeground(TurboismThemeTokens.textMuted(mode));
        applyStatusBannerColors(loadingLabel, statusBannerUnavailable, mode);
        graphPanel.repaint();
        setVisible(true);
        toFront();
    }

    @Override
    public void showLoading() {
        statusBannerUnavailable = false;
        loadingLabel.setText(localization.text("status.loading"));
        applyStatusBannerColors(loadingLabel, false, TurboismThemeTokens.currentColorMode());
        loadingLabel.setVisible(true);
    }

    @Override
    public void showSnapshot(final ClipMaskViewerState.Snapshot snapshot) {
        state.apply(snapshot);
        statusBannerUnavailable = false;
        loadingLabel.setVisible(false);
        refreshViews();
    }

    @Override
    public void showUnavailable() {
        state.clear();
        selectionGuard.reset();
        activeSelectedGuid = null;
        statusBannerUnavailable = true;
        loadingLabel.setText(localization.text("status.unavailable"));
        applyStatusBannerColors(loadingLabel, true, TurboismThemeTokens.currentColorMode());
        loadingLabel.setVisible(true);
        refreshViews();
    }

    private void refreshViews() {
        selectionGuard.runSuppressed(() -> {
            updateTopInfo();
            graphPanel.rebuild();
            graphPanel.repaint();
            maskModel.fireRefresh();
            userModel.fireRefresh();
        });
        applyHighlight(readHighlightedGuids());
        updateSelectionActionStates();
    }

    @Override
    public void dispose() {
        if (released) {
            return;
        }
        super.dispose();
        release();
        onClosed.run();
    }

    private void release() {
        if (released) {
            return;
        }
        released = true;
        final Registration current = activeStatusRegistration;
        activeStatusRegistration = null;
        if (current != null) {
            current.close();
        }
    }

    private void updateTopInfo() {
        countLabel.setText(localization.format(
                "stats.summary", state.countUniqueMasks(), state.records().size(), state.countWithMasks()));
        final int conflicts = state.countOrderConflicts();
        orderConflictLabel.setForeground(orderConflictColor(TurboismThemeTokens.currentColorMode()));
        orderConflictLabel.setText(conflicts > 0 ? localization.format("stats.order.conflicts", conflicts) : "");
        final boolean hasConflicts = conflicts > 0;
        selectConflictsButton.setVisible(hasConflicts);
        selectConflictsButton.setEnabled(hasConflicts && coordinator.isSelectionAvailable());
        normalizeConflictsButton.setVisible(hasConflicts);
        normalizeConflictsButton.setEnabled(hasConflicts && coordinator.isEditingAvailable());
    }

    private void updateSelectionActionStates() {
        final boolean selectionAvailable = coordinator.isSelectionAvailable();
        final boolean editingAvailable = coordinator.isEditingAvailable();
        readOnlyLabel.setVisible(!selectionAvailable || !editingAvailable);

        final String guid = currentSelectedGuid();
        final ClipMaskRecord record = guid == null ? null : state.byGuid().get(guid);
        final boolean hasGuid = guid != null && !guid.isBlank();
        final boolean hasUsers =
                hasGuid && !state.maskUsers().getOrDefault(guid, List.of()).isEmpty();
        final boolean hasMasks = record != null && record.hasMasks();

        copyGuidButton.setEnabled(hasGuid);
        selectUsersButton.setEnabled(hasUsers && selectionAvailable);
        toggleInvertButton.setEnabled(hasMasks && editingAvailable);
        removeMaskButton.setEnabled(hasMasks && editingAvailable);
        clearMasksButton.setEnabled(hasMasks && editingAvailable);
    }

    /** Resolves the theme-aware warning color for {@code orderConflictLabel}. */
    static Color orderConflictColor(final UiHostColorMode mode) {
        return TurboismThemeTokens.warningForeground(mode);
    }

    /** Applies theme-aware colors and border styling to the shared status banner. */
    static void applyStatusBannerColors(final JLabel banner, final boolean unavailable, final UiHostColorMode mode) {
        final TurboismThemeTokens.BannerColors colors =
                unavailable ? TurboismThemeTokens.warningBanner(mode) : TurboismThemeTokens.infoBanner(mode);
        banner.setBackground(colors.background());
        banner.setForeground(colors.foreground());
        banner.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(colors.border(), 1), BorderFactory.createEmptyBorder(6, 10, 6, 10)));
    }

    /** Applies both background and contrasting foreground colors to a highlighted table cell. */
    static void applyHighlightedRowColors(final Component component, final UiHostColorMode mode) {
        final TurboismThemeTokens.HighlightColors highlight = TurboismThemeTokens.tableHighlight(mode);
        component.setBackground(highlight.background());
        component.setForeground(highlight.foreground());
    }

    // ── Bidirectional selection sync with echo prevention ───────────

    private Set<String> readHighlightedGuids() {
        try {
            final SelectionSnapshot selection = context.cubismRead().selection();
            final Set<String> guids = new LinkedHashSet<>();
            for (String rawId : selection.selectedObjectIds()) {
                addResolvedHighlightIds(rawId, guids);
            }
            selection.activeArtMeshId().ifPresent(rawId -> addResolvedHighlightIds(rawId, guids));
            return guids;
        } catch (RuntimeException unavailable) {
            return Set.of();
        }
    }

    /** Updates the viewer from a detached Cubism selection summary. */
    @Override
    public void applySelection(final SelectionSummary summary) {
        final Set<String> incoming = new LinkedHashSet<>();
        summary.selectedArtMeshIds().forEach(id -> addResolvedHighlightIds(id.value(), incoming));
        summary.selectedModelObjectIds().forEach(id -> addResolvedHighlightIds(id.value(), incoming));
        if (SwingUtilities.isEventDispatchThread()) {
            applyHighlight(incoming);
        } else {
            SwingUtilities.invokeLater(() -> applyHighlight(incoming));
        }
    }

    private void addResolvedHighlightIds(final String rawId, final Set<String> out) {
        if (rawId == null || rawId.isBlank()) {
            return;
        }
        out.add(rawId);
        final ClipMaskRecord byGuid = state.byGuid().get(rawId);
        if (byGuid != null) {
            if (!byGuid.id().isBlank()) {
                out.add(byGuid.id());
            }
            return;
        }
        for (ClipMaskRecord record : state.records()) {
            if (record != null && rawId.equals(record.id())) {
                out.add(record.guid());
            }
        }
    }

    private void applyHighlight(final Set<String> guids) {
        selectionGuard.runExternalSync(guids, () -> {
            graphPanel.setHighlightedGuids(guids);
            maskModel.setHighlightedGuids(guids);
            userModel.setHighlightedGuids(guids);
        });
    }

    private void onViewerSelectedGuid(final String guid, final boolean focusViewport) {
        if (guid == null || guid.isBlank()) {
            return;
        }
        activeSelectedGuid = guid;
        updateSelectionActionStates();
        final ClipMaskRecord record = state.byGuid().get(guid);
        final String targetId = ClipMaskEditCoordinator.resolveTargetId(record, guid);
        if (targetId == null) {
            return;
        }
        final Set<String> syncIds = new LinkedHashSet<>();
        syncIds.add(guid);
        syncIds.add(targetId);
        if (!selectionGuard.shouldEmitOutgoing(syncIds, focusViewport)) {
            return;
        }
        if (!coordinator.isSelectionAvailable()) {
            return;
        }
        final ModelSelectionResult result = coordinator.selectArtMesh(record, guid, focusViewport);
        reportSelectionResult(result, record == null ? ClipMaskRecordAdapter.shortGuid(guid) : record.displayName(), 1);
    }

    private void selectMaskUsers(final String maskGuid, final boolean focusViewport) {
        final List<ClipMaskRecord> users = state.maskUsers().getOrDefault(maskGuid, List.of());
        if (users.isEmpty()) {
            return;
        }
        selectBatch(users, focusViewport);
    }

    private void selectAllConflictArtMeshes(final boolean focusViewport) {
        final List<ClipMaskRecord> members = state.normalizationPlan().allConflictMembers();
        if (members.isEmpty()) {
            return;
        }
        selectBatch(members, focusViewport);
    }

    private void selectConflictGroupArtMeshes(
            final ClipMaskAnalyzer.OrderConflictGroup group, final boolean focusViewport) {
        if (group == null || group.members().isEmpty()) {
            return;
        }
        selectBatch(group.members(), focusViewport);
    }

    private void selectBatch(final List<ClipMaskRecord> records, final boolean focusViewport) {
        final Set<String> syncIds = new LinkedHashSet<>();
        for (ClipMaskRecord record : records) {
            if (record != null) {
                syncIds.add(record.guid());
                final String targetId = ClipMaskEditCoordinator.resolveTargetId(record, null);
                if (targetId != null) {
                    syncIds.add(targetId);
                }
            }
        }
        if (!selectionGuard.shouldEmitOutgoing(syncIds, true)) {
            return;
        }
        final ModelSelectionResult result = coordinator.selectArtMeshes(records, focusViewport);
        reportSelectionResult(result, "", records.size());
    }

    private void reportSelectionResult(final ModelSelectionResult result, final String label, final int count) {
        if (result == null) {
            return;
        }
        if (result.isSuccess()) {
            if (count <= 1) {
                notifyStatus(localization.format("status.selected.one", label));
            } else {
                notifyStatus(localization.format("status.selected.many", count));
            }
        } else {
            notifyStatus(localization.format("status.selection.unavailable", result.detail()));
        }
    }

    // ── Transactional authoring actions ─────────────────────────────

    private void normalizeAllOrderConflicts() {
        final ClipMaskAnalyzer.NormalizationPlan plan = state.normalizationPlan();
        if (plan.isEmpty()) {
            notifyStatus(localization.text("status.no.change"));
            return;
        }
        final String title = localization.text("confirm.normalize.title");
        final String message = localization.format(
                "confirm.normalize.message",
                plan.affectedCount(),
                plan.conflictGroups().size(),
                formatNormalizationSampleNames(plan));
        if (!confirmationPrompter.confirm(this, title, message)) {
            return;
        }
        final EditResult result = coordinator.normalizeOrderConflicts(plan);
        handleEditResult(result, localization.format("status.normalized.conflicts", result.affectedCount()));
    }

    private String formatNormalizationSampleNames(final ClipMaskAnalyzer.NormalizationPlan plan) {
        final List<ClipMaskAnalyzer.NormalizationEntry> entries = plan.entries();
        final int limit = Math.min(entries.size(), MAX_CONFIRM_SAMPLE_NAMES);
        final List<String> names = new ArrayList<>(limit);
        for (int index = 0; index < limit; index++) {
            names.add(entries.get(index).target().displayName());
        }
        final String joined = String.join(", ", names);
        final int remaining = entries.size() - limit;
        if (remaining > 0) {
            return joined + localization.format("confirm.normalize.more", remaining);
        }
        return joined;
    }

    private void removeSingleMask(final ClipMaskRecord target, final String maskGuid) {
        final ClipMaskRecord maskRecord = state.byGuid().get(maskGuid);
        final String maskName =
                maskRecord != null ? maskRecord.displayName() : ClipMaskRecordAdapter.shortGuid(maskGuid);
        final EditResult result = coordinator.removeSingleMask(target, maskGuid);
        handleEditResult(result, localization.format("status.removed.mask", maskName, target.displayName()));
    }

    private void toggleInvertedMask(final ClipMaskRecord target) {
        final EditResult result = coordinator.toggleInvertedMask(target);
        handleEditResult(result, localization.format("status.inverted.toggled", target.displayName()));
    }

    private void clearAllMasks(final ClipMaskRecord target) {
        if (target == null) {
            return;
        }
        if (!target.hasMasks() && !target.inverted()) {
            notifyStatus(localization.text("status.no.change"));
            return;
        }
        final String title = localization.text("confirm.clear.masks.title");
        final String invertedLabel = localization.text(target.inverted() ? "confirm.value.yes" : "confirm.value.no");
        final String message = localization.format(
                "confirm.clear.masks.message",
                target.displayName(),
                target.orderedMaskGuids().size(),
                invertedLabel);
        if (!confirmationPrompter.confirm(this, title, message)) {
            return;
        }
        final EditResult result = coordinator.clearAllMasks(target);
        handleEditResult(result, localization.format("status.cleared.masks", target.displayName()));
    }

    private static boolean showConfirmDialog(final Component parent, final String title, final String message) {
        final int choice = JOptionPane.showConfirmDialog(
                parent, message, title, JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
        return choice == JOptionPane.OK_OPTION;
    }

    private void handleEditResult(final EditResult result, final String committedMessage) {
        if (result == null) {
            return;
        }
        switch (result.status()) {
            case COMMITTED -> {
                notifyStatus(committedMessage);
                refreshAction.run();
            }
            case NO_CHANGE -> notifyStatus(localization.text("status.no.change"));
            case UNSUPPORTED_VERSION -> notifyStatus(localization.text("status.inverted.cubism40"));
            case UNAVAILABLE -> notifyStatus(localization.text("status.edit.unavailable"));
            case ROLLED_BACK -> notifyStatus(localization.format("status.edit.rolled.back", result.detail()));
            case FAILED -> notifyStatus(localization.format("status.edit.failed", result.detail()));
        }
        updateTopInfo();
        updateSelectionActionStates();
    }

    // ── Context menus & table wiring ────────────────────────────────

    private void showGraphContextMenu(final String guid, final Component invoker, final int x, final int y) {
        activeSelectedGuid = guid;
        updateSelectionActionStates();
        final ClipMaskRecord record = state.byGuid().get(guid);
        final JPopupMenu menu = buildContextMenu(guid, record);
        menu.show(invoker, x, y);
    }

    private void wireTableInteractions(final JTable table, final boolean maskPrimary) {
        table.getSelectionModel().addListSelectionListener(event -> {
            if (event.getValueIsAdjusting() || selectionGuard.isApplyingExternalSelection()) {
                return;
            }
            final String guid = maskPrimary ? selectedMaskTableGuid() : selectedUserTableGuid();
            if (guid != null) {
                onViewerSelectedGuid(guid, focusViewportCheckBox.isSelected());
            } else {
                activeSelectedGuid = null;
                updateSelectionActionStates();
            }
        });
        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(final MouseEvent event) {
                maybeShowTablePopup(event);
            }

            @Override
            public void mouseReleased(final MouseEvent event) {
                maybeShowTablePopup(event);
            }

            @Override
            public void mouseClicked(final MouseEvent event) {
                if (SwingUtilities.isRightMouseButton(event) || event.getClickCount() != 2) {
                    return;
                }
                final int viewRow = table.rowAtPoint(event.getPoint());
                if (viewRow < 0) {
                    return;
                }
                final int modelRow = table.convertRowIndexToModel(viewRow);
                final String guid =
                        maskPrimary ? maskModel.getMaskGuidAt(modelRow) : guidOf(userModel.getUserAt(modelRow));
                if (guid != null) {
                    onViewerSelectedGuid(guid, true);
                }
            }

            private void maybeShowTablePopup(final MouseEvent event) {
                if (!event.isPopupTrigger()) {
                    return;
                }
                final int viewRow = table.rowAtPoint(event.getPoint());
                if (viewRow < 0) {
                    return;
                }
                selectionGuard.runSuppressed(() -> table.setRowSelectionInterval(viewRow, viewRow));
                final int modelRow = table.convertRowIndexToModel(viewRow);
                final String guid =
                        maskPrimary ? maskModel.getMaskGuidAt(modelRow) : guidOf(userModel.getUserAt(modelRow));
                if (guid == null) {
                    return;
                }
                activeSelectedGuid = guid;
                updateSelectionActionStates();
                final ClipMaskRecord record = state.byGuid().get(guid);
                final JPopupMenu menu = buildContextMenu(guid, record);
                menu.show(table, event.getX(), event.getY());
            }
        });
    }

    private JPopupMenu buildContextMenu(final String guid, final ClipMaskRecord record) {
        final JPopupMenu menu = new JPopupMenu();
        final boolean selectionAvailable = coordinator.isSelectionAvailable();
        final boolean editingAvailable = coordinator.isEditingAvailable();

        final JMenuItem selectItem = new JMenuItem(localization.text("action.select.in.editor"));
        selectItem.setEnabled(selectionAvailable);
        selectItem.addActionListener(ignored -> onViewerSelectedGuid(guid, false));
        menu.add(selectItem);

        final JMenuItem focusItem = new JMenuItem(localization.text("action.select.focus"));
        focusItem.setEnabled(selectionAvailable);
        focusItem.addActionListener(ignored -> onViewerSelectedGuid(guid, true));
        menu.add(focusItem);

        final List<ClipMaskRecord> users = state.maskUsers().getOrDefault(guid, List.of());
        if (!users.isEmpty()) {
            final JMenuItem selectUsersItem = new JMenuItem(localization.text("action.select.users"));
            selectUsersItem.setEnabled(selectionAvailable);
            selectUsersItem.addActionListener(ignored -> selectMaskUsers(guid, focusViewportCheckBox.isSelected()));
            menu.add(selectUsersItem);
        }

        final ClipMaskAnalyzer.OrderConflictGroup conflictGroup = findConflictGroupContaining(guid);
        if (conflictGroup != null) {
            final JMenuItem selectConflictItem = new JMenuItem(localization.text("action.select.conflicts"));
            selectConflictItem.setEnabled(selectionAvailable);
            selectConflictItem.addActionListener(
                    ignored -> selectConflictGroupArtMeshes(conflictGroup, focusViewportCheckBox.isSelected()));
            menu.add(selectConflictItem);
        }

        if (record != null && record.hasMasks()) {
            menu.addSeparator();
            final JMenu removeMenu = new JMenu(localization.text("menu.remove.mask"));
            removeMenu.setEnabled(editingAvailable);
            populateRemoveMaskItems(removeMenu, record);
            menu.add(removeMenu);

            final JMenuItem invertItem = new JMenuItem(localization.text("action.toggle.invert"));
            invertItem.setEnabled(editingAvailable);
            invertItem.addActionListener(ignored -> toggleInvertedMask(record));
            menu.add(invertItem);

            final JMenuItem clearItem = new JMenuItem(localization.text("action.clear.masks"));
            clearItem.setEnabled(editingAvailable);
            clearItem.addActionListener(ignored -> clearAllMasks(record));
            menu.add(clearItem);
        }

        menu.addSeparator();
        final JMenuItem copyItem = new JMenuItem(localization.text("action.copy.guid"));
        copyItem.addActionListener(ignored -> copyGuid(guid));
        menu.add(copyItem);
        return menu;
    }

    private void populateRemoveMaskItems(final javax.swing.JComponent container, final ClipMaskRecord record) {
        final boolean editingAvailable = coordinator.isEditingAvailable();
        for (String maskGuid : record.orderedMaskGuids()) {
            final ClipMaskRecord maskRecord = state.byGuid().get(maskGuid);
            final String label =
                    maskRecord != null ? maskRecord.displayName() : ClipMaskRecordAdapter.shortGuid(maskGuid);
            final JMenuItem item = new JMenuItem(label);
            item.setEnabled(editingAvailable);
            item.addActionListener(ignored -> removeSingleMask(record, maskGuid));
            container.add(item);
        }
    }

    private ClipMaskAnalyzer.OrderConflictGroup findConflictGroupContaining(final String guid) {
        if (guid == null) {
            return null;
        }
        for (ClipMaskAnalyzer.OrderConflictGroup group : state.orderConflictGroups()) {
            for (ClipMaskRecord member : group.members()) {
                if (guid.equals(member.guid())) {
                    return group;
                }
            }
        }
        return null;
    }

    private String currentSelectedGuid() {
        if (MODE_TABLE_MASK.equals(activeMode)) {
            final String guid = selectedMaskTableGuid();
            return guid != null ? guid : activeSelectedGuid;
        }
        if (MODE_TABLE_USER.equals(activeMode)) {
            final String guid = selectedUserTableGuid();
            return guid != null ? guid : activeSelectedGuid;
        }
        final String graphGuid = graphPanel.selectedGuid();
        return graphGuid != null ? graphGuid : activeSelectedGuid;
    }

    private ClipMaskRecord currentSelectedRecord() {
        final String guid = currentSelectedGuid();
        return guid == null ? null : state.byGuid().get(guid);
    }

    private String selectedMaskTableGuid() {
        final int viewRow = maskTable.getSelectedRow();
        if (viewRow < 0) {
            return null;
        }
        return maskModel.getMaskGuidAt(maskTable.convertRowIndexToModel(viewRow));
    }

    private ClipMaskRecord selectedUserTableRecord() {
        final int viewRow = userTable.getSelectedRow();
        if (viewRow < 0) {
            return null;
        }
        return userModel.getUserAt(userTable.convertRowIndexToModel(viewRow));
    }

    private String selectedUserTableGuid() {
        return guidOf(selectedUserTableRecord());
    }

    private static String guidOf(final ClipMaskRecord record) {
        return record == null ? null : record.guid();
    }

    // ── Copy GUID & status notification ─────────────────────────────

    private void copyGuid(final String guid) {
        try {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(guid), null);
            notifyStatus(localization.format("status.copied", guid));
        } catch (RuntimeException failure) {
            logger.warn("Clip Mask Viewer GUID copy failed safely: " + failure.getMessage());
        }
    }

    private void notifyStatus(final String message) {
        if (released) {
            return;
        }
        final Registration next;
        try {
            next = context.services()
                    .require(UiHostCapabilityService.class)
                    .notifyStatus(new StatusNotification(STATUS_NOTIFY_ID, "INFO", message));
        } catch (RuntimeException unavailable) {
            logger.warn("Clip Mask Viewer status notification unavailable");
            return;
        }
        if (next == null) {
            return;
        }
        if (released) {
            next.close();
            return;
        }
        final Registration previous = activeStatusRegistration;
        activeStatusRegistration = next;
        if (previous != null) {
            previous.close();
        }
    }

    private JTable buildTable(final javax.swing.table.AbstractTableModel model) {
        final JTable table = new JTable(model);
        table.setRowHeight(22);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setFillsViewportHeight(true);
        table.getTableHeader().setReorderingAllowed(false);
        final TableCellRenderer baseRenderer = table.getDefaultRenderer(Object.class);
        final DefaultTableCellRenderer renderer = new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(
                    final JTable table,
                    final Object value,
                    final boolean isSelected,
                    final boolean hasFocus,
                    final int row,
                    final int column) {
                final Component component =
                        baseRenderer.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
                if (!isSelected
                        && model instanceof ClipMaskTableModels.MaskPrimaryTableModel mask
                        && mask.isRowHighlighted(table.convertRowIndexToModel(row))) {
                    applyHighlightedRowColors(component, TurboismThemeTokens.colorMode(table));
                } else if (!isSelected
                        && model instanceof ClipMaskTableModels.UserPrimaryTableModel user
                        && user.isRowHighlighted(table.convertRowIndexToModel(row))) {
                    applyHighlightedRowColors(component, TurboismThemeTokens.colorMode(table));
                }
                return component;
            }
        };
        renderer.setVerticalAlignment(JLabel.TOP);
        table.getColumnModel().getColumn(0).setCellRenderer(renderer);
        table.getColumnModel().getColumn(1).setCellRenderer(renderer);
        table.getColumnModel().getColumn(2).setCellRenderer(renderer);
        table.getColumnModel().getColumn(3).setCellRenderer(renderer);
        table.getColumnModel().getColumn(0).setPreferredWidth(200);
        table.getColumnModel().getColumn(1).setPreferredWidth(120);
        table.getColumnModel().getColumn(2).setPreferredWidth(90);
        table.getColumnModel().getColumn(3).setPreferredWidth(490);
        return table;
    }
}
