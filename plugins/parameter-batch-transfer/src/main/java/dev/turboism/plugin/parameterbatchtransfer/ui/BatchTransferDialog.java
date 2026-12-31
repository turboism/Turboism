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
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSeparator;
import javax.swing.KeyStroke;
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
    private static final int SIMILAR_DIALOG_WIDTH = 460;
    private static final int SIMILAR_SCROLL_MAX_HEIGHT = 240;
    private static final int SIMILAR_SCROLL_MIN_HEIGHT = 72;
    private static final int SIMILAR_ROW_HEIGHT = 22;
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
    private static final String KEY_STATUS_NO_CHANGES = "dialog.status.noChanges";
    private static final String KEY_STATUS_PENDING_CHANGES = "dialog.status.pendingChanges";
    private static final String KEY_STATUS_MIRROR_MATCHED = "dialog.status.mirrorMatched";
    private static final String KEY_STATUS_MIRROR_NONE = "dialog.status.mirrorNone";
    private static final String KEY_STATUS_SCOPE_PRESERVED = "dialog.status.scopePreserved";
    private static final String KEY_STATUS_SCOPE_PRESERVED_HIDDEN = "dialog.status.scopePreservedHidden";
    private static final String KEY_STATUS_SCOPE_HIDDEN = "dialog.status.scopeHidden";
    private static final String KEY_STATUS_SCOPE_CONFLICTS = "dialog.status.scopeConflicts";
    private static final String KEY_STATUS_SCOPE_CONFLICTS_HIDDEN = "dialog.status.scopeConflictsHidden";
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

    record RowDraft(ParameterId target, boolean invert) {
        RowDraft {
            target = Objects.requireNonNull(target, "target");
        }

        boolean isActive(final ParameterId sourceId) {
            return invert || !sourceId.equals(target);
        }
    }

    record ResolvedDrafts(
            List<ParameterId> targets,
            List<Boolean> inverts,
            int preservedCount,
            int conflictResetCount,
            int hiddenCount) {
        ResolvedDrafts {
            targets = List.copyOf(Objects.requireNonNull(targets, "targets"));
            inverts = List.copyOf(Objects.requireNonNull(inverts, "inverts"));
        }
    }

    record SimilarChangesView(JPanel content, JScrollPane scrollPane, JButton confirmButton, JButton cancelButton) {}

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
    /** Confirm button. */
    private final JButton confirmButton;
    /** Inline status feedback label. */
    private final JLabel statusLabel;
    /** Rows container. */
    private final JPanel rowsContainer;
    /** Target combos. */
    private final List<JComboBox<BoundParameterSnapshot>> targetCombos = new ArrayList<>();
    /** Invert checks. */
    private final List<JCheckBox> invertChecks = new ArrayList<>();
    /** Draft edits keyed by source parameter across owner scopes. */
    private final Map<ParameterId, RowDraft> drafts = new HashMap<>();
    /** Active session. */
    private ParameterBatchTransferService.Session activeSession;
    /** Last targets. */
    private List<ParameterId> lastTargets = List.of();
    /** Updating targets. */
    private boolean updatingTargets;
    /** Updating invert checkboxes. */
    private boolean updatingInverts;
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
        this.confirmButton = new JButton(localization.text("dialog.confirm"));
        this.statusLabel = new JLabel(pendingStatusMessage(localization, 0));
        this.statusLabel.setHorizontalAlignment(SwingConstants.LEFT);
        this.rowsContainer = new JPanel(new BorderLayout());

        final JPanel root = new JPanel(new BorderLayout(0, 8));
        root.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        root.add(buildHeader(), BorderLayout.NORTH);
        root.add(buildRows(activeSession), BorderLayout.CENTER);
        root.add(buildActions(), BorderLayout.SOUTH);

        setContentPane(root);
        getRootPane()
                .registerKeyboardAction(
                        event -> dispose(),
                        KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                        JComponent.WHEN_IN_FOCUSED_WINDOW);
        syncConfirmState(null);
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
        invertAll.addActionListener(event -> onInvertAllChanged());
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
        final ResolvedDrafts resolved = populateRows(activeSession);
        syncInvertAllCheckBox();
        syncConfirmState(scopeFeedbackMessage(localization, resolved));
        rowsContainer.revalidate();
        rowsContainer.repaint();
    }

    static ResolvedDrafts resolveDrafts(
            final ParameterBatchTransferService service,
            final ParameterBatchTransferService.Session session,
            final Map<ParameterId, RowDraft> drafts) {
        Objects.requireNonNull(service, "service");
        Objects.requireNonNull(session, "session");
        Objects.requireNonNull(drafts, "drafts");
        final int rowCount = session.bound().size();
        final List<ParameterId> requestedTargets = new ArrayList<>(rowCount);
        final List<Boolean> inverts = new ArrayList<>(rowCount);
        final Set<ParameterId> visibleSources = new HashSet<>(rowCount);
        for (final BoundParameterSnapshot source : session.bound()) {
            final ParameterId sourceId = source.parameterId();
            visibleSources.add(sourceId);
            final RowDraft draft = drafts.get(sourceId);
            if (draft != null && draft.isActive(sourceId)) {
                requestedTargets.add(draft.target());
                inverts.add(draft.invert());
            } else {
                requestedTargets.add(sourceId);
                inverts.add(false);
            }
        }
        final List<ParameterId> normalizedTargets = normalizeTargets(service, session, requestedTargets);
        int preservedCount = 0;
        int conflictResetCount = 0;
        for (int index = 0; index < rowCount; index++) {
            final ParameterId sourceId = session.bound().get(index).parameterId();
            final RowDraft draft = drafts.get(sourceId);
            if (draft == null || !draft.isActive(sourceId)) {
                continue;
            }
            final ParameterId requestedTarget = requestedTargets.get(index);
            final ParameterId normalizedTarget = normalizedTargets.get(index);
            if (!requestedTarget.equals(sourceId) && !normalizedTarget.equals(requestedTarget)) {
                conflictResetCount++;
            }
            if (Boolean.TRUE.equals(inverts.get(index)) || !normalizedTarget.equals(sourceId)) {
                preservedCount++;
            }
        }
        int hiddenCount = 0;
        for (final Map.Entry<ParameterId, RowDraft> entry : drafts.entrySet()) {
            if (!visibleSources.contains(entry.getKey()) && entry.getValue().isActive(entry.getKey())) {
                hiddenCount++;
            }
        }
        return new ResolvedDrafts(normalizedTargets, inverts, preservedCount, conflictResetCount, hiddenCount);
    }

    static int countActiveChanges(
            final ParameterBatchTransferService.Session session,
            final List<ParameterId> targets,
            final List<Boolean> inverts) {
        Objects.requireNonNull(session, "session");
        Objects.requireNonNull(targets, "targets");
        Objects.requireNonNull(inverts, "inverts");
        final int rowCount = session.bound().size();
        if (targets.size() != rowCount || inverts.size() != rowCount) {
            throw new IllegalArgumentException("targets and inverts must match bound row count");
        }
        int count = 0;
        for (int index = 0; index < rowCount; index++) {
            final ParameterId sourceId = session.bound().get(index).parameterId();
            final ParameterId targetId = targets.get(index);
            if (Boolean.TRUE.equals(inverts.get(index)) || (targetId != null && !sourceId.equals(targetId))) {
                count++;
            }
        }
        return count;
    }

    static String pendingStatusMessage(final PluginLocalization localization, final int activeChangeCount) {
        Objects.requireNonNull(localization, "localization");
        if (activeChangeCount <= 0) {
            return localization.text(KEY_STATUS_NO_CHANGES);
        }
        return localization.format(KEY_STATUS_PENDING_CHANGES, activeChangeCount);
    }

    static String mirrorFeedbackMessage(final PluginLocalization localization, final int matchedCount) {
        Objects.requireNonNull(localization, "localization");
        if (matchedCount <= 0) {
            return localization.text(KEY_STATUS_MIRROR_NONE);
        }
        return localization.format(KEY_STATUS_MIRROR_MATCHED, matchedCount);
    }

    static String scopeFeedbackMessage(final PluginLocalization localization, final ResolvedDrafts resolved) {
        Objects.requireNonNull(localization, "localization");
        Objects.requireNonNull(resolved, "resolved");
        final int preserved = resolved.preservedCount();
        final int conflicts = resolved.conflictResetCount();
        final int hidden = resolved.hiddenCount();
        if (preserved == 0 && conflicts == 0 && hidden == 0) {
            return null;
        }
        if (conflicts > 0) {
            if (hidden > 0) {
                return localization.format(KEY_STATUS_SCOPE_CONFLICTS_HIDDEN, preserved, conflicts, hidden);
            }
            return localization.format(KEY_STATUS_SCOPE_CONFLICTS, preserved, conflicts);
        }
        if (preserved > 0 && hidden > 0) {
            return localization.format(KEY_STATUS_SCOPE_PRESERVED_HIDDEN, preserved, hidden);
        }
        if (preserved > 0) {
            return localization.format(KEY_STATUS_SCOPE_PRESERVED, preserved);
        }
        return localization.format(KEY_STATUS_SCOPE_HIDDEN, hidden);
    }

    static String formatSimilarChangeLine(final ParameterBatchTransferService.SimilarChange change) {
        Objects.requireNonNull(change, "change");
        return change.source().label() + CHANGE_ARROW + change.target().label();
    }

    static SimilarChangesView buildSimilarChangesView(
            final PluginLocalization localization,
            final List<ParameterBatchTransferService.SimilarChange> suggestions,
            final Runnable onConfirm,
            final Runnable onCancel) {
        Objects.requireNonNull(localization, "localization");
        Objects.requireNonNull(suggestions, "suggestions");
        Objects.requireNonNull(onConfirm, "onConfirm");
        Objects.requireNonNull(onCancel, "onCancel");

        final JPanel listPanel = new JPanel();
        listPanel.setLayout(new BoxLayout(listPanel, BoxLayout.Y_AXIS));
        listPanel.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
        for (final ParameterBatchTransferService.SimilarChange change : suggestions) {
            final JLabel rowLabel = new JLabel(formatSimilarChangeLine(change));
            rowLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
            rowLabel.setBorder(BorderFactory.createEmptyBorder(2, 0, 2, 0));
            listPanel.add(rowLabel);
        }

        final JPanel listWrapper = new JPanel(new BorderLayout());
        listWrapper.add(listPanel, BorderLayout.NORTH);
        final JScrollPane scrollPane = new JScrollPane(listWrapper);
        scrollPane.getVerticalScrollBar().setUnitIncrement(16);
        final int preferredHeight = Math.min(
                SIMILAR_SCROLL_MAX_HEIGHT,
                Math.max(SIMILAR_SCROLL_MIN_HEIGHT, suggestions.size() * SIMILAR_ROW_HEIGHT + 16));
        scrollPane.setPreferredSize(new Dimension(SIMILAR_DIALOG_WIDTH, preferredHeight));

        final JButton yesButton = new JButton(localization.text(KEY_SIMILAR_CHANGE_YES));
        yesButton.addActionListener(event -> onConfirm.run());
        final JButton noButton = new JButton(localization.text(KEY_SIMILAR_CHANGE_NO));
        noButton.addActionListener(event -> onCancel.run());

        final JPanel buttonBar = new JPanel(new FlowLayout(FlowLayout.RIGHT, COLUMN_HORIZONTAL_GAP, 0));
        buttonBar.add(yesButton);
        buttonBar.add(noButton);

        final JPanel footer = new JPanel(new BorderLayout(0, HEADER_VERTICAL_GAP));
        footer.add(new JLabel(localization.text(KEY_SIMILAR_CHANGE_QUESTION)), BorderLayout.NORTH);
        footer.add(buttonBar, BorderLayout.SOUTH);

        final JPanel content = new JPanel(new BorderLayout(0, 8));
        content.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        content.add(new JLabel(localization.text(KEY_SIMILAR_CHANGE_HEADER)), BorderLayout.NORTH);
        content.add(scrollPane, BorderLayout.CENTER);
        content.add(footer, BorderLayout.SOUTH);

        return new SimilarChangesView(content, scrollPane, yesButton, noButton);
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

    private ResolvedDrafts populateRows(final ParameterBatchTransferService.Session session) {
        targetCombos.clear();
        invertChecks.clear();
        lastTargets = List.of();
        rowsContainer.removeAll();
        final ResolvedDrafts resolved = resolveDrafts(service, session, drafts);
        final List<RowComponents> components = new ArrayList<>(session.bound().size());
        final MarkerListRenderer renderer = new MarkerListRenderer();
        for (int rowIndex = 0; rowIndex < session.bound().size(); rowIndex++) {
            final BoundParameterSnapshot source = session.bound().get(rowIndex);
            final int capturedRowIndex = rowIndex;
            final JComboBox<BoundParameterSnapshot> combo = new JComboBox<>();
            combo.setRenderer(renderer);
            combo.setPreferredSize(new Dimension(0, combo.getPreferredSize().height));
            targetCombos.add(combo);
            combo.addActionListener(event -> onTargetChanged(capturedRowIndex));
            final JCheckBox invert = new JCheckBox();
            invert.setHorizontalAlignment(SwingConstants.CENTER);
            invert.setSelected(Boolean.TRUE.equals(resolved.inverts().get(rowIndex)));
            invert.addActionListener(event -> onInvertChanged());
            final Dimension invertColumnSize = new Dimension(INVERT_COLUMN_WIDTH, invert.getPreferredSize().height);
            invert.setPreferredSize(invertColumnSize);
            invert.setMinimumSize(invertColumnSize);
            invertChecks.add(invert);
            final JComponent sourceComponent = sourceView(session, source);
            sourceComponent.setPreferredSize(new Dimension(0, sourceComponent.getPreferredSize().height));
            components.add(new RowComponents(sourceComponent, combo, invert));
        }
        final JPanel rows = layoutRows(components);
        applyTargetSelection(resolved.targets());
        rowsContainer.add(rows, BorderLayout.NORTH);
        return resolved;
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
        final JButton cancel = new JButton(localization.text("dialog.cancel"));
        confirmButton.addActionListener(event -> {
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
        actions.add(confirmButton);
        actions.add(cancel);
        getRootPane().setDefaultButton(confirmButton);

        final JPanel statusBar = new JPanel(new BorderLayout());
        statusBar.setBorder(BorderFactory.createEmptyBorder(2, 2, 0, 2));
        statusBar.add(statusLabel, BorderLayout.CENTER);

        final JPanel south = new JPanel(new BorderLayout(0, HEADER_VERTICAL_GAP));
        south.add(new JSeparator(), BorderLayout.NORTH);
        south.add(statusBar, BorderLayout.CENTER);
        south.add(actions, BorderLayout.SOUTH);
        return south;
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
            syncConfirmState(mirrorFeedbackMessage(localization, 0));
            return;
        }
        final List<ParameterId> updated = new ArrayList<>(lastTargets);
        for (final ParameterBatchTransferService.SimilarChange match : matches) {
            updated.set(match.rowIndex(), match.target().parameterId());
        }
        applyTargetSelection(updated);
        recordActiveDrafts();
        syncConfirmState(mirrorFeedbackMessage(localization, matches.size()));
    }

    private void onTargetChanged(final int editedRowIndex) {
        if (updatingTargets) return;
        final ParameterId previousTarget = editedRowIndex < lastTargets.size() ? lastTargets.get(editedRowIndex) : null;
        refreshTargetCombos();
        recordActiveDrafts();
        syncConfirmState(null);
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

    private void onInvertChanged() {
        if (updatingInverts) {
            return;
        }
        recordActiveDrafts();
        syncInvertAllCheckBox();
        syncConfirmState(null);
    }

    private void onInvertAllChanged() {
        if (updatingInverts) {
            return;
        }
        final boolean selected = invertAll.isSelected();
        updatingInverts = true;
        try {
            invertChecks.forEach(check -> check.setSelected(selected));
        } finally {
            updatingInverts = false;
        }
        recordActiveDrafts();
        syncConfirmState(null);
    }

    private void syncInvertAllCheckBox() {
        final boolean allSelected =
                !invertChecks.isEmpty() && invertChecks.stream().allMatch(JCheckBox::isSelected);
        updatingInverts = true;
        try {
            invertAll.setSelected(allSelected);
        } finally {
            updatingInverts = false;
        }
    }

    private void recordActiveDrafts() {
        for (int index = 0; index < activeSession.bound().size(); index++) {
            final ParameterId sourceId = activeSession.bound().get(index).parameterId();
            final ParameterId targetId = index < lastTargets.size() ? lastTargets.get(index) : sourceId;
            final boolean invert =
                    index < invertChecks.size() && invertChecks.get(index).isSelected();
            final RowDraft draft = new RowDraft(targetId != null ? targetId : sourceId, invert);
            if (draft.isActive(sourceId)) {
                drafts.put(sourceId, draft);
            } else {
                drafts.remove(sourceId);
            }
        }
    }

    private void syncConfirmState(final String statusOverride) {
        final List<Boolean> inverts =
                invertChecks.stream().map(JCheckBox::isSelected).toList();
        final int activeCount = lastTargets.size() == activeSession.bound().size()
                        && inverts.size() == activeSession.bound().size()
                ? countActiveChanges(activeSession, lastTargets, inverts)
                : 0;
        confirmButton.setEnabled(activeCount > 0);
        statusLabel.setText(statusOverride != null ? statusOverride : pendingStatusMessage(localization, activeCount));
    }

    private void promptAndApplySimilarChanges(final List<ParameterBatchTransferService.SimilarChange> suggestions) {
        if (!isDisplayable()) {
            return;
        }
        final JDialog confirmDialog =
                TurboismWindowFactory.dialog(this, localization.text(KEY_SIMILAR_CHANGE_TITLE), true);
        if (confirmDialog == null) {
            return;
        }
        TurboismWindowFactory.style(confirmDialog);
        final AtomicBoolean confirmed = new AtomicBoolean(false);
        final SimilarChangesView view = buildSimilarChangesView(
                localization,
                suggestions,
                () -> {
                    confirmed.set(true);
                    confirmDialog.dispose();
                },
                confirmDialog::dispose);
        confirmDialog.setContentPane(view.content());
        confirmDialog.getRootPane().setDefaultButton(view.confirmButton());
        confirmDialog
                .getRootPane()
                .registerKeyboardAction(
                        event -> confirmDialog.dispose(),
                        KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                        JComponent.WHEN_IN_FOCUSED_WINDOW);
        confirmDialog.setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        confirmDialog.pack();
        confirmDialog.setLocationRelativeTo(this);
        confirmDialog.setVisible(true);
        if (!confirmed.get()) {
            return;
        }
        final List<ParameterId> updated = new ArrayList<>(lastTargets);
        for (final ParameterBatchTransferService.SimilarChange suggestion : suggestions) {
            updated.set(suggestion.rowIndex(), suggestion.target().parameterId());
        }
        applyTargetSelection(updated);
        recordActiveDrafts();
        syncConfirmState(null);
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
