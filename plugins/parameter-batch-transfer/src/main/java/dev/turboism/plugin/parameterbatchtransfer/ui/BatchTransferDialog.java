package dev.turboism.plugin.parameterbatchtransfer.ui;

import dev.turboism.plugin.parameterbatchtransfer.domain.BatchTransferRow;
import dev.turboism.plugin.parameterbatchtransfer.domain.BoundParameterSnapshot;
import dev.turboism.plugin.parameterbatchtransfer.service.ParameterBatchTransferService;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ParameterBindingTarget;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import javax.swing.BorderFactory;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSeparator;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;

/**
 * Plugin-owned modal Swing dialog for one batch-transfer session.
 *
 * <p>One row per bound parameter: source label with M/C markers, a target
 * combo filtered by the service, and an invert checkbox. Header checkbox
 * selects inversion for all rows; M/C legend explains the markers. When the
 * auto-replace option is enabled, changing one row prompts to apply inferred
 * similar changes to untouched rows.</p>
 */
public final class BatchTransferDialog extends JDialog {

    private static final int DIALOG_WIDTH = 760;
    private static final int SCROLL_MAX_HEIGHT = 420;
    private static final int SCROLL_MIN_HEIGHT = 180;
    private static final int ROW_HEIGHT = 32;
    private static final int HEADER_VERTICAL_GAP = 6;
    private static final int COLUMN_HORIZONTAL_GAP = 8;
    private static final int LEGEND_HORIZONTAL_GAP = 4;
    private static final int INVERT_COLUMN_WIDTH = 96;
    private static final double SOURCE_COLUMN_WEIGHT = 0.46;
    private static final double TARGET_COLUMN_WEIGHT = 0.54;
    private static final String KEY_DIALOG_TITLE = "dialog.title";
    private static final String KEY_DIALOG_TITLE_MULTI = "dialog.titleMulti";
    private static final String KEY_BOUND_OBJECTS_TOOLTIP = "dialog.boundObjectsTooltip";
    private static final String KEY_SCOPE_LABEL = "dialog.scopeLabel";
    private static final String KEY_SCOPE_ALL = "dialog.scopeAll";
    private static final String KEY_AUTO_REPLACE_SIMILAR = "dialog.autoReplaceSimilar";
    private static final String KEY_AUTO_MATCH_MIRROR = "dialog.autoMatchMirror";
    private static final String KEY_SIMILAR_CHANGE_TITLE = "dialog.similarChange.title";
    private static final String KEY_SIMILAR_CHANGE_HEADER = "dialog.similarChange.header";
    private static final String KEY_SIMILAR_CHANGE_QUESTION = "dialog.similarChange.question";
    private static final String KEY_SIMILAR_CHANGE_YES = "dialog.similarChange.yes";
    private static final String KEY_SIMILAR_CHANGE_NO = "dialog.similarChange.no";
    private static final String CHANGE_ARROW = " => ";
    private static final String OWNER_COUNT_PREFIX = "x";

    /**
     * Confirmed dialog output pairing the active owner scope with the selected rows.
     *
     * @param session the session
     * @param rows the rows
     */
    public record SelectionResult(ParameterBatchTransferService.Session session, List<BatchTransferRow> rows) {
        /**
         * Creates a new {@code SelectionResult} instance.
         *
         * @param session the session
         * @param rows the rows
         */
        public SelectionResult {
            session = Objects.requireNonNull(session, "session");
            rows = List.copyOf(Objects.requireNonNull(rows, "rows"));
        }
    }

    private record ScopeOption(ParameterBindingTarget owner, String label) {
        @Override
        public String toString() {
            return label;
        }
    }

    /** Localization. */
    private final PluginLocalization localization;
    /** Service. */
    private final ParameterBatchTransferService service;
    /** Root session. */
    private final ParameterBatchTransferService.Session rootSession;
    /** Auto replace similar. */
    private final JCheckBox autoReplaceSimilar;
    /** Invert all. */
    private final JCheckBox invertAll;
    /** Rows container. */
    private final JPanel rowsContainer;
    /** Target combos. */
    private final List<JComboBox<BoundParameterSnapshot>> targetCombos = new ArrayList<>();
    /** Invert checks. */
    private final List<JCheckBox> invertChecks = new ArrayList<>();
    /** Active session. */
    private ParameterBatchTransferService.Session activeSession;
    /** Last targets. */
    private List<ParameterId> lastTargets = List.of();
    /** Updating targets. */
    private boolean updatingTargets;
    /** Result. */
    private SelectionResult result;

    /**
     * Creates a new {@code BatchTransferDialog} instance.
     *
     * @param localization the localization
     * @param service the service
     * @param session the session
     */
    public BatchTransferDialog(
            final PluginLocalization localization,
            final ParameterBatchTransferService service,
            final ParameterBatchTransferService.Session session) {
        super(TurboismWindowFactory.editorOwner(), dialogTitle(localization, session), ModalityType.APPLICATION_MODAL);
        TurboismWindowFactory.style(this);
        this.localization = localization;
        this.service = service;
        this.rootSession = session;
        this.activeSession = session;
        this.autoReplaceSimilar = new JCheckBox(localization.text(KEY_AUTO_REPLACE_SIMILAR), true);
        this.autoReplaceSimilar.setOpaque(false);
        this.invertAll = new JCheckBox(localization.text("dialog.invertAll"));
        this.rowsContainer = new JPanel(new BorderLayout());

        final JPanel root = new JPanel(new BorderLayout(0, 8));
        root.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        root.add(buildHeader(), BorderLayout.NORTH);
        root.add(buildRows(activeSession), BorderLayout.CENTER);
        root.add(buildActions(), BorderLayout.SOUTH);

        setContentPane(root);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        pack();
        setLocationRelativeTo(getOwner());
    }

    /**
     * Shows the dialog and returns the confirmed scope and rows, or {@code null} when cancelled.
     *
     * @return the show dialog
     */
    public SelectionResult showDialog() {
        setVisible(true);
        return result;
    }

    static ParameterBatchTransferService.Session resolveScopeSession(
            final ParameterBatchTransferService.Session rootSession, final ParameterBindingTarget selectedOwner) {
        Objects.requireNonNull(rootSession, "rootSession");
        return selectedOwner == null ? rootSession : rootSession.forOwner(selectedOwner);
    }

    private JPanel buildHeader() {
        final JPanel legend = new JPanel(new FlowLayout(FlowLayout.LEFT, LEGEND_HORIZONTAL_GAP, 0));
        legend.setOpaque(false);
        legend.add(markerLabel("M", Font.BOLD));
        legend.add(new JLabel(localization.text("dialog.legend.morph")));
        legend.add(markerLabel("C", Font.BOLD));
        legend.add(new JLabel(localization.text("dialog.legend.combined")));

        final JButton autoMatchMirror = new JButton(localization.text(KEY_AUTO_MATCH_MIRROR));
        autoMatchMirror.addActionListener(event -> applyMirrorMatches());
        final JPanel rightOptions = new JPanel(new FlowLayout(FlowLayout.RIGHT, COLUMN_HORIZONTAL_GAP, 0));
        rightOptions.setOpaque(false);
        rightOptions.add(autoMatchMirror);
        rightOptions.add(autoReplaceSimilar);

        final JPanel optionsBar = new JPanel(new BorderLayout(COLUMN_HORIZONTAL_GAP, 0));
        optionsBar.add(legend, BorderLayout.WEST);
        optionsBar.add(rightOptions, BorderLayout.EAST);

        final JPanel topControls = new JPanel(new BorderLayout(0, HEADER_VERTICAL_GAP));
        if (rootSession.owners().size() > 1) {
            topControls.add(buildScopeBar(), BorderLayout.NORTH);
        }
        topControls.add(optionsBar, BorderLayout.SOUTH);

        final JPanel header = new JPanel(new GridBagLayout());
        final GridBagConstraints constraints = new GridBagConstraints();
        constraints.gridy = 0;
        constraints.fill = GridBagConstraints.HORIZONTAL;
        constraints.insets = new Insets(2, 0, 2, COLUMN_HORIZONTAL_GAP);

        final JLabel sourceLabel = centeredLabel(localization.text("dialog.sourceColumn"));
        sourceLabel.setPreferredSize(new Dimension(0, sourceLabel.getPreferredSize().height));
        constraints.gridx = 0;
        constraints.weightx = SOURCE_COLUMN_WEIGHT;
        header.add(sourceLabel, constraints);

        final JLabel targetLabel = centeredLabel(localization.text("dialog.targetColumn"));
        targetLabel.setPreferredSize(new Dimension(0, targetLabel.getPreferredSize().height));
        constraints.gridx = 1;
        constraints.weightx = TARGET_COLUMN_WEIGHT;
        header.add(targetLabel, constraints);

        invertAll.setOpaque(false);
        invertAll.setToolTipText(localization.text("dialog.invertColumn"));
        invertAll.setHorizontalAlignment(SwingConstants.CENTER);
        final Dimension invertColumnSize = new Dimension(INVERT_COLUMN_WIDTH, invertAll.getPreferredSize().height);
        invertAll.setPreferredSize(invertColumnSize);
        invertAll.setMinimumSize(invertColumnSize);
        invertAll.addActionListener(event -> {
            final boolean selected = invertAll.isSelected();
            invertChecks.forEach(check -> check.setSelected(selected));
        });
        constraints.gridx = 2;
        constraints.weightx = 0.0;
        constraints.fill = GridBagConstraints.NONE;
        constraints.anchor = GridBagConstraints.CENTER;
        constraints.insets = new Insets(2, 0, 2, 0);
        header.add(invertAll, constraints);

        final JPanel north = new JPanel(new BorderLayout(0, HEADER_VERTICAL_GAP));
        north.add(topControls, BorderLayout.NORTH);
        north.add(new JSeparator(), BorderLayout.CENTER);
        north.add(header, BorderLayout.SOUTH);
        return north;
    }

    private JPanel buildScopeBar() {
        final List<ScopeOption> options = new ArrayList<>(rootSession.owners().size() + 1);
        options.add(new ScopeOption(
                null, localization.format(KEY_SCOPE_ALL, rootSession.owners().size())));
        for (final ParameterBindingTarget owner : rootSession.owners()) {
            options.add(new ScopeOption(owner, rootSession.labelFor(owner)));
        }
        final JComboBox<ScopeOption> scopeCombo = new JComboBox<>(options.toArray(new ScopeOption[0]));
        scopeCombo.addActionListener(event -> {
            final Object selected = scopeCombo.getSelectedItem();
            if (selected instanceof ScopeOption option) {
                onScopeChanged(option.owner());
            }
        });
        final JPanel bar = new JPanel(new BorderLayout(COLUMN_HORIZONTAL_GAP, 0));
        bar.add(new JLabel(localization.text(KEY_SCOPE_LABEL)), BorderLayout.WEST);
        bar.add(scopeCombo, BorderLayout.CENTER);
        return bar;
    }

    private void onScopeChanged(final ParameterBindingTarget selectedOwner) {
        activeSession = resolveScopeSession(rootSession, selectedOwner);
        invertAll.setSelected(false);
        populateRows(activeSession);
        rowsContainer.revalidate();
        rowsContainer.repaint();
    }

    static String formatSimilarChangesMessage(
            final PluginLocalization localization,
            final List<ParameterBatchTransferService.SimilarChange> suggestions) {
        final StringBuilder builder = new StringBuilder();
        builder.append(localization.text(KEY_SIMILAR_CHANGE_HEADER)).append("\n\n");
        for (final ParameterBatchTransferService.SimilarChange change : suggestions) {
            builder.append(change.source().label())
                    .append(CHANGE_ARROW)
                    .append(change.target().label())
                    .append('\n');
        }
        builder.append('\n').append(localization.text(KEY_SIMILAR_CHANGE_QUESTION));
        return builder.toString();
    }

    private JScrollPane buildRows(final ParameterBatchTransferService.Session session) {
        populateRows(session);
        final JScrollPane scroll = new JScrollPane(rowsContainer);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.setPreferredSize(new Dimension(
                DIALOG_WIDTH,
                Math.min(
                        SCROLL_MAX_HEIGHT,
                        Math.max(SCROLL_MIN_HEIGHT, session.bound().size() * ROW_HEIGHT))));
        return scroll;
    }

    private void populateRows(final ParameterBatchTransferService.Session session) {
        targetCombos.clear();
        invertChecks.clear();
        lastTargets = List.of();
        rowsContainer.removeAll();
        final List<RowComponents> components = new ArrayList<>(session.bound().size());
        final List<ParameterId> initialTargets = new ArrayList<>(session.bound().size());
        final MarkerListRenderer renderer = new MarkerListRenderer();
        for (final BoundParameterSnapshot source : session.bound()) {
            final int rowIndex = targetCombos.size();
            final JComboBox<BoundParameterSnapshot> combo = new JComboBox<>();
            combo.setRenderer(renderer);
            combo.setPreferredSize(new Dimension(0, combo.getPreferredSize().height));
            targetCombos.add(combo);
            initialTargets.add(source.parameterId());
            combo.addActionListener(event -> onTargetChanged(rowIndex));
            final JCheckBox invert = new JCheckBox();
            invert.setHorizontalAlignment(SwingConstants.CENTER);
            final Dimension invertColumnSize = new Dimension(INVERT_COLUMN_WIDTH, invert.getPreferredSize().height);
            invert.setPreferredSize(invertColumnSize);
            invert.setMinimumSize(invertColumnSize);
            invertChecks.add(invert);
            final JComponent sourceComponent = sourceView(session, source);
            sourceComponent.setPreferredSize(new Dimension(0, sourceComponent.getPreferredSize().height));
            components.add(new RowComponents(sourceComponent, combo, invert));
        }
        final JPanel rows = layoutRows(components);
        applyTargetSelection(initialTargets);
        rowsContainer.add(rows, BorderLayout.NORTH);
    }

    static JPanel layoutRows(final List<RowComponents> components) {
        final JPanel rows = new JPanel(new GridBagLayout());
        final GridBagConstraints constraints = new GridBagConstraints();
        constraints.gridy = 0;
        for (final RowComponents row : components) {
            constraints.gridx = 0;
            constraints.weightx = SOURCE_COLUMN_WEIGHT;
            constraints.fill = GridBagConstraints.HORIZONTAL;
            constraints.anchor = GridBagConstraints.WEST;
            constraints.insets = new Insets(2, 0, 2, COLUMN_HORIZONTAL_GAP);
            rows.add(row.source(), constraints);
            constraints.gridx = 1;
            constraints.weightx = TARGET_COLUMN_WEIGHT;
            constraints.fill = GridBagConstraints.HORIZONTAL;
            constraints.anchor = GridBagConstraints.WEST;
            constraints.insets = new Insets(2, 0, 2, COLUMN_HORIZONTAL_GAP);
            rows.add(row.target(), constraints);
            constraints.gridx = 2;
            constraints.weightx = 0.0;
            constraints.fill = GridBagConstraints.NONE;
            constraints.anchor = GridBagConstraints.CENTER;
            constraints.insets = new Insets(2, 0, 2, 0);
            rows.add(row.invert(), constraints);
            constraints.gridy++;
        }
        return rows;
    }

    record RowComponents(JComponent source, JComponent target, JComponent invert) {}

    private JPanel buildActions() {
        final JButton confirm = new JButton(localization.text("dialog.confirm"));
        final JButton cancel = new JButton(localization.text("dialog.cancel"));
        confirm.addActionListener(event -> {
            final List<BatchTransferRow> rows = new ArrayList<>();
            for (int index = 0; index < targetCombos.size(); index++) {
                rows.add(new BatchTransferRow(
                        activeSession.bound().get(index),
                        ((BoundParameterSnapshot) targetCombos.get(index).getSelectedItem()).parameterId(),
                        invertChecks.get(index).isSelected()));
            }
            result = new SelectionResult(activeSession, rows);
            dispose();
        });
        cancel.addActionListener(event -> dispose());
        final JPanel actions = new JPanel();
        actions.add(confirm);
        actions.add(cancel);
        getRootPane().setDefaultButton(confirm);
        return actions;
    }

    static List<BoundParameterSnapshot> availableTargets(
            final ParameterBatchTransferService service,
            final ParameterBatchTransferService.Session session,
            final BoundParameterSnapshot source,
            final Set<ParameterId> reserved) {
        return service.targetCandidates(session, source).stream()
                .filter(candidate -> candidate.parameterId().equals(source.parameterId())
                        || !reserved.contains(candidate.parameterId()))
                .toList();
    }

    static List<BoundParameterSnapshot> availableTargetsForOwners(
            final ParameterBatchTransferService service,
            final ParameterBatchTransferService.Session session,
            final BoundParameterSnapshot source,
            final Map<ParameterBindingTarget, Set<ParameterId>> reservedByOwner) {
        final List<ParameterBindingTarget> sourceOwners = session.ownersFor(source.parameterId());
        return service.targetCandidates(session, source).stream()
                .filter(candidate -> candidate.parameterId().equals(source.parameterId())
                        || !isReservedForAnyOwner(candidate.parameterId(), sourceOwners, reservedByOwner))
                .toList();
    }

    static List<ParameterId> normalizeTargets(
            final ParameterBatchTransferService service,
            final ParameterBatchTransferService.Session session,
            final List<ParameterId> requested) {
        if (requested.size() != session.bound().size()) {
            throw new IllegalArgumentException("requested target count must match bound rows");
        }
        final boolean ownerScoped = !session.ownersByParameter().isEmpty();
        final Set<ParameterId> reserved = new HashSet<>();
        final Map<ParameterBindingTarget, Set<ParameterId>> reservedByOwner = new HashMap<>();
        final ArrayList<ParameterId> normalized = new ArrayList<>(requested.size());
        for (int index = 0; index < requested.size(); index++) {
            final BoundParameterSnapshot source = session.bound().get(index);
            final List<BoundParameterSnapshot> candidates = ownerScoped
                    ? availableTargetsForOwners(service, session, source, reservedByOwner)
                    : availableTargets(service, session, source, reserved);
            final ParameterId desired = requested.get(index);
            final ParameterId selected = desired != null
                            && candidates.stream()
                                    .anyMatch(
                                            candidate -> candidate.parameterId().equals(desired))
                    ? desired
                    : source.parameterId();
            normalized.add(selected);
            if (!selected.equals(source.parameterId())) {
                if (ownerScoped) {
                    reserveForOwners(selected, session.ownersFor(source.parameterId()), reservedByOwner);
                } else {
                    reserved.add(selected);
                }
            }
        }
        return List.copyOf(normalized);
    }

    private void applyMirrorMatches() {
        if (updatingTargets || lastTargets.isEmpty()) {
            return;
        }
        final List<ParameterBatchTransferService.SimilarChange> matches =
                service.findMirrorChanges(activeSession, lastTargets);
        if (matches.isEmpty()) {
            return;
        }
        final List<ParameterId> updated = new ArrayList<>(lastTargets);
        for (final ParameterBatchTransferService.SimilarChange match : matches) {
            updated.set(match.rowIndex(), match.target().parameterId());
        }
        applyTargetSelection(updated);
    }

    private void onTargetChanged(final int editedRowIndex) {
        if (updatingTargets) return;
        final ParameterId previousTarget = editedRowIndex < lastTargets.size() ? lastTargets.get(editedRowIndex) : null;
        refreshTargetCombos();
        if (!autoReplaceSimilar.isSelected() || editedRowIndex >= lastTargets.size()) {
            return;
        }
        final ParameterId currentTarget = lastTargets.get(editedRowIndex);
        final ParameterId sourceId = activeSession.bound().get(editedRowIndex).parameterId();
        if (currentTarget == null || currentTarget.equals(previousTarget) || currentTarget.equals(sourceId)) {
            return;
        }
        final List<ParameterBatchTransferService.SimilarChange> suggestions =
                service.findSimilarChanges(activeSession, lastTargets, editedRowIndex);
        if (!suggestions.isEmpty()) {
            SwingUtilities.invokeLater(() -> promptAndApplySimilarChanges(suggestions));
        }
    }

    private void promptAndApplySimilarChanges(final List<ParameterBatchTransferService.SimilarChange> suggestions) {
        if (!isDisplayable()) {
            return;
        }
        final Object[] options = {localization.text(KEY_SIMILAR_CHANGE_YES), localization.text(KEY_SIMILAR_CHANGE_NO)};
        final int choice = JOptionPane.showOptionDialog(
                this,
                formatSimilarChangesMessage(localization, suggestions),
                localization.text(KEY_SIMILAR_CHANGE_TITLE),
                JOptionPane.YES_NO_OPTION,
                JOptionPane.QUESTION_MESSAGE,
                null,
                options,
                options[0]);
        if (choice != 0) {
            return;
        }
        final List<ParameterId> updated = new ArrayList<>(lastTargets);
        for (final ParameterBatchTransferService.SimilarChange suggestion : suggestions) {
            updated.set(suggestion.rowIndex(), suggestion.target().parameterId());
        }
        applyTargetSelection(updated);
    }

    private void refreshTargetCombos() {
        final List<ParameterId> requested = targetCombos.stream()
                .map(BatchTransferDialog::selectedParameterId)
                .toList();
        applyTargetSelection(requested);
    }

    private void applyTargetSelection(final List<ParameterId> requested) {
        if (updatingTargets) return;
        updatingTargets = true;
        try {
            final List<ParameterId> normalized = normalizeTargets(service, activeSession, requested);
            final boolean ownerScoped = !activeSession.ownersByParameter().isEmpty();
            final Set<ParameterId> reserved = new HashSet<>();
            final Map<ParameterBindingTarget, Set<ParameterId>> reservedByOwner = new HashMap<>();
            for (int index = 0; index < targetCombos.size(); index++) {
                final BoundParameterSnapshot source = activeSession.bound().get(index);
                final List<BoundParameterSnapshot> candidates = ownerScoped
                        ? availableTargetsForOwners(service, activeSession, source, reservedByOwner)
                        : availableTargets(service, activeSession, source, reserved);
                final ParameterId selectedId = normalized.get(index);
                final BoundParameterSnapshot selected = candidates.stream()
                        .filter(candidate -> candidate.parameterId().equals(selectedId))
                        .findFirst()
                        .orElseThrow(() -> new IllegalStateException("Normalized target is unavailable"));
                final JComboBox<BoundParameterSnapshot> combo = targetCombos.get(index);
                if (!modelMatches(combo, candidates)) {
                    combo.setModel(new DefaultComboBoxModel<>(candidates.toArray(new BoundParameterSnapshot[0])));
                }
                if (!Objects.equals(combo.getSelectedItem(), selected)) {
                    combo.setSelectedItem(selected);
                }
                if (!selectedId.equals(source.parameterId())) {
                    if (ownerScoped) {
                        reserveForOwners(selectedId, activeSession.ownersFor(source.parameterId()), reservedByOwner);
                    } else {
                        reserved.add(selectedId);
                    }
                }
            }
            lastTargets = normalized;
        } finally {
            updatingTargets = false;
        }
    }

    private static boolean modelMatches(
            final JComboBox<BoundParameterSnapshot> combo, final List<BoundParameterSnapshot> candidates) {
        if (combo.getItemCount() != candidates.size()) {
            return false;
        }
        for (int index = 0; index < candidates.size(); index++) {
            if (!Objects.equals(combo.getItemAt(index), candidates.get(index))) {
                return false;
            }
        }
        return true;
    }

    private static ParameterId selectedParameterId(final JComboBox<BoundParameterSnapshot> combo) {
        final Object selected = combo.getSelectedItem();
        return selected instanceof BoundParameterSnapshot snapshot ? snapshot.parameterId() : null;
    }

    private static String dialogTitle(
            final PluginLocalization localization, final ParameterBatchTransferService.Session session) {
        final int ownerCount = session.owners().size();
        if (ownerCount > 1) {
            return localization.format(KEY_DIALOG_TITLE_MULTI, ownerCount);
        }
        return localization.text(KEY_DIALOG_TITLE);
    }

    private static boolean isReservedForAnyOwner(
            final ParameterId candidateId,
            final List<ParameterBindingTarget> owners,
            final Map<ParameterBindingTarget, Set<ParameterId>> reservedByOwner) {
        for (final ParameterBindingTarget owner : owners) {
            final Set<ParameterId> reserved = reservedByOwner.get(owner);
            if (reserved != null && reserved.contains(candidateId)) {
                return true;
            }
        }
        return false;
    }

    private static void reserveForOwners(
            final ParameterId targetId,
            final List<ParameterBindingTarget> owners,
            final Map<ParameterBindingTarget, Set<ParameterId>> reservedByOwner) {
        for (final ParameterBindingTarget owner : owners) {
            reservedByOwner.computeIfAbsent(owner, ignored -> new HashSet<>()).add(targetId);
        }
    }

    private JComponent sourceView(
            final ParameterBatchTransferService.Session session, final BoundParameterSnapshot source) {
        final JPanel panel = new JPanel(new BorderLayout(6, 0));
        panel.add(markerLabel(source.markers(), Font.PLAIN), BorderLayout.WEST);
        panel.add(new JLabel(source.label()), BorderLayout.CENTER);
        if (session.owners().size() > 1) {
            final int ownerCount = session.ownersFor(source.parameterId()).size();
            if (ownerCount > 1) {
                final JLabel countLabel = new JLabel(OWNER_COUNT_PREFIX + ownerCount);
                countLabel.setHorizontalAlignment(SwingConstants.RIGHT);
                panel.add(countLabel, BorderLayout.EAST);
            }
            if (ownerCount > 0) {
                panel.setToolTipText(localization.format(KEY_BOUND_OBJECTS_TOOLTIP, ownerCount));
            }
        }
        return panel;
    }

    private static JLabel markerLabel(final String markers, final int style) {
        final JLabel label = new JLabel(markers);
        label.setFont(label.getFont().deriveFont(style));
        label.setHorizontalAlignment(SwingConstants.CENTER);
        label.setPreferredSize(new Dimension(24, 18));
        label.setMinimumSize(new Dimension(24, 18));
        return label;
    }

    private static JLabel centeredLabel(final String text) {
        final JLabel label = new JLabel(text);
        label.setHorizontalAlignment(SwingConstants.CENTER);
        return label;
    }

    private static final class MarkerListRenderer extends javax.swing.DefaultListCellRenderer {
        @Override
        public Component getListCellRendererComponent(
                final javax.swing.JList<?> list,
                final Object value,
                final int index,
                final boolean isSelected,
                final boolean cellHasFocus) {
            final JLabel label = (JLabel) super.getListCellRendererComponent(
                    list,
                    value instanceof BoundParameterSnapshot snapshot ? snapshot.label() : value,
                    index,
                    isSelected,
                    cellHasFocus);
            if (value instanceof BoundParameterSnapshot snapshot
                    && !snapshot.markers().isEmpty()) {
                label.setText(snapshot.markers() + "  " + snapshot.label());
            }
            return label;
        }
    }
}
