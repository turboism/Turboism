package dev.turboism.plugin.clipmaskviewer.ui;

import dev.turboism.plugin.clipmaskviewer.domain.ClipMaskRecordAdapter;
import dev.turboism.plugin.clipmaskviewer.domain.ClipMaskViewerState;
import dev.turboism.sdk.cubism.SelectionSnapshot;
import dev.turboism.sdk.cubism.clipmask.ClipMaskTargetKind;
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
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSlider;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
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
 * Clip-mask viewer window, a MODELESS read-only JDialog.
 *
 * <p>Three modes, Graph, mask table, and user table, with statistics on top and a refresh that
 * re-reads the SDK service. A read-only selection bridge highlights the editor selection, and a
 * graph node click copies the GUID and calls notifyStatus.</p>
 */
public final class ClipMaskViewerWindow extends JDialog implements WindowView {

    private static final String MODE_GRAPH = "graph";
    private static final String MODE_TABLE_MASK = "tmask";
    private static final String MODE_TABLE_USER = "tuser";
    private static final String STATUS_NOTIFY_ID = "clipmask-viewer.copied";

    /** Localization. */
    private final PluginLocalization localization;
    /** Context. */
    private final PluginContext context;
    /** Logger. */
    private final PluginLogger logger;
    /** Refresh action. */
    private final Runnable refreshAction;
    /** On closed. */
    private final Runnable onClosed;
    /** State. */
    private final ClipMaskViewerState state = new ClipMaskViewerState();
    /** Released. */
    private boolean released;

    /** Count label. */
    private final JLabel countLabel;
    /** Order conflict label. */
    private final JLabel orderConflictLabel;
    /** Loading label. */
    private final JLabel loadingLabel;
    /** Graph panel. */
    private final GraphPanel graphPanel;
    /** Mask model. */
    private final ClipMaskTableModels.MaskPrimaryTableModel maskModel;
    /** User model. */
    private final ClipMaskTableModels.UserPrimaryTableModel userModel;
    /** Mask table. */
    private final JTable maskTable;
    /** User table. */
    private final JTable userTable;
    /** Cards. */
    private final CardLayout cards;
    /** Center. */
    private final JPanel center;

    /** Status registrations. */
    private final List<Registration> statusRegistrations = new ArrayList<>();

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
        super((java.awt.Frame) null, localization.text("window.title"), false);
        TurboismWindowFactory.style(this);
        this.localization = Objects.requireNonNull(localization, "localization");
        this.context = Objects.requireNonNull(context, "context");
        this.logger = context.logger();
        this.refreshAction = Objects.requireNonNull(refreshAction, "refreshAction");
        this.onClosed = Objects.requireNonNull(onClosed, "onClosed");
        setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);

        final JPanel root = new JPanel(new BorderLayout(0, 6));
        root.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        final JPanel topBar = new JPanel(new BorderLayout());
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
        modePanel.add(Box.createHorizontalStrut(10));
        final JButton refreshButton = new JButton(localization.text("action.refresh"));
        modePanel.add(refreshButton);
        final JCheckBox showUnrelated = new JCheckBox(localization.text("checkbox.show.unrelated"), false);
        modePanel.add(showUnrelated);

        final JPanel rightInfoPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        orderConflictLabel = new JLabel();
        orderConflictLabel.setFont(orderConflictLabel.getFont().deriveFont(Font.PLAIN, 11f));
        orderConflictLabel.setForeground(orderConflictColor(TurboismThemeTokens.currentColorMode()));
        countLabel = new JLabel();
        countLabel.setFont(countLabel.getFont().deriveFont(Font.BOLD, 12f));
        rightInfoPanel.add(orderConflictLabel);
        rightInfoPanel.add(countLabel);

        topBar.add(modePanel, BorderLayout.WEST);
        topBar.add(rightInfoPanel, BorderLayout.EAST);
        root.add(topBar, BorderLayout.NORTH);

        cards = new CardLayout();
        center = new JPanel(cards);
        graphPanel = new GraphPanel(state, localization, this::copyGuid);
        graphPanel.setShowUnrelated(false);
        maskModel = new ClipMaskTableModels.MaskPrimaryTableModel(state, localization);
        userModel = new ClipMaskTableModels.UserPrimaryTableModel(state, localization);
        maskTable = buildTable(maskModel);
        userTable = buildTable(userModel);

        final JPanel graphCard = new JPanel(new BorderLayout());
        loadingLabel = new JLabel(localization.text("status.loading"), JLabel.CENTER);
        loadingLabel.setFont(loadingLabel.getFont().deriveFont(Font.BOLD, 14f));
        graphCard.add(loadingLabel, BorderLayout.NORTH);
        graphCard.add(new JScrollPane(graphPanel), BorderLayout.CENTER);
        center.add(graphCard, MODE_GRAPH);
        center.add(new JScrollPane(maskTable), MODE_TABLE_MASK);
        center.add(new JScrollPane(userTable), MODE_TABLE_USER);
        root.add(center, BorderLayout.CENTER);

        final JPanel footer = new JPanel(new BorderLayout());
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
            graphPanel.setAllowedTargetKinds(allowed);
            maskModel.setAllowedTargetKinds(allowed);
            userModel.setAllowedTargetKinds(allowed);
        };
        for (ClipMaskTargetKind kind : ClipMaskTargetKind.values()) {
            final JCheckBox box = new JCheckBox(ClipMaskRecordAdapter.targetKindLabel(kind, localization), true);
            box.addActionListener(ignored -> applyTargetKinds.run());
            kindCheckBoxes.put(kind, box);
            kindFilterBar.add(box);
        }
        final JPanel zoomBar = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        final JPanel filterBar = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        final JTextField filterField = new JTextField(14);
        filterField.setPreferredSize(new Dimension(140, filterField.getPreferredSize().height));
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
            maskSorter.setRowFilter(rowFilter);
            userSorter.setRowFilter(rowFilter);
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
        footer.add(kindFilterBar, BorderLayout.WEST);
        footer.add(filterBar, BorderLayout.CENTER);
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
            cards.show(center, MODE_GRAPH);
            zoomBar.setVisible(true);
        });
        btnTableMask.addActionListener(ignored -> {
            cards.show(center, MODE_TABLE_MASK);
            zoomBar.setVisible(false);
        });
        btnTableUser.addActionListener(ignored -> {
            cards.show(center, MODE_TABLE_USER);
            zoomBar.setVisible(false);
        });
        refreshButton.addActionListener(ignored -> refreshAction.run());
        showUnrelated.addActionListener(ignored -> {
            graphPanel.setShowUnrelated(showUnrelated.isSelected());
            graphPanel.rebuild();
            graphPanel.repaint();
        });

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(final WindowEvent event) {
                release();
                onClosed.run();
            }
        });

        setContentPane(root);
        setSize(new Dimension(900, 620));
        setLocationByPlatform(true);
    }

    @Override
    public void showAndFront() {
        orderConflictLabel.setForeground(orderConflictColor(TurboismThemeTokens.currentColorMode()));
        graphPanel.repaint();
        setVisible(true);
        toFront();
    }

    @Override
    public void showLoading() {
        loadingLabel.setText(localization.text("status.loading"));
        loadingLabel.setVisible(true);
    }

    @Override
    public void showSnapshot(final ClipMaskViewerState.Snapshot snapshot) {
        state.apply(snapshot);
        loadingLabel.setVisible(false);
        refreshViews();
    }

    @Override
    public void showUnavailable() {
        state.clear();
        loadingLabel.setText(localization.text("status.unavailable"));
        loadingLabel.setVisible(true);
        refreshViews();
    }

    private void refreshViews() {
        updateTopInfo();
        graphPanel.rebuild();
        graphPanel.repaint();
        maskModel.fireRefresh();
        userModel.fireRefresh();
        applyHighlight(readHighlightedGuids());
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
        for (Registration status : statusRegistrations) {
            status.close();
        }
        statusRegistrations.clear();
    }

    private void updateTopInfo() {
        countLabel.setText(localization.format(
                "stats.summary", state.countUniqueMasks(), state.records().size(), state.countWithMasks()));
        final int conflicts = state.countOrderConflicts();
        orderConflictLabel.setForeground(orderConflictColor(TurboismThemeTokens.currentColorMode()));
        orderConflictLabel.setText(conflicts > 0 ? localization.format("stats.order.conflicts", conflicts) : "");
    }

    /** Resolves the theme-aware warning color for {@code orderConflictLabel}. */
    static Color orderConflictColor(final UiHostColorMode mode) {
        return TurboismThemeTokens.warningForeground(mode);
    }

    /** Applies both background and contrasting foreground colors to a highlighted table cell. */
    static void applyHighlightedRowColors(final Component component, final UiHostColorMode mode) {
        final TurboismThemeTokens.HighlightColors highlight = TurboismThemeTokens.tableHighlight(mode);
        component.setBackground(highlight.background());
        component.setForeground(highlight.foreground());
    }

    // ── Selection bridge, read-only ──────────────────────────────────

    private Set<String> readHighlightedGuids() {
        try {
            final SelectionSnapshot selection = context.cubismRead().selection();
            final Set<String> guids = new LinkedHashSet<>(selection.selectedObjectIds());
            selection.activeArtMeshId().ifPresent(guids::add);
            return guids;
        } catch (RuntimeException unavailable) {
            return Set.of();
        }
    }

    /** Updates the viewer from a detached Cubism selection summary. */
    @Override
    public void applySelection(final SelectionSummary summary) {
        final Set<String> guids = new LinkedHashSet<>();
        summary.selectedArtMeshIds().forEach(id -> guids.add(id.value()));
        summary.selectedModelObjectIds().forEach(id -> guids.add(id.value()));
        SwingUtilities.invokeLater(() -> applyHighlight(guids));
    }

    private void applyHighlight(final Set<String> guids) {
        graphPanel.setHighlightedGuids(guids);
        maskModel.setHighlightedGuids(guids);
        userModel.setHighlightedGuids(guids);
    }

    // ── 复制 GUID ───────────────────────────────────────────────────

    private void copyGuid(final String guid) {
        try {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(guid), null);
            notifyStatus(localization.format("status.copied", guid));
        } catch (RuntimeException failure) {
            logger.warn("Clip Mask Viewer GUID copy failed safely: " + failure.getMessage());
        }
    }

    private void notifyStatus(final String message) {
        try {
            statusRegistrations.add(context.services()
                    .require(UiHostCapabilityService.class)
                    .notifyStatus(new StatusNotification(STATUS_NOTIFY_ID, "INFO", message)));
        } catch (RuntimeException unavailable) {
            logger.warn("Clip Mask Viewer status notification unavailable");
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
